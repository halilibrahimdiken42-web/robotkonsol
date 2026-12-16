package com.robotkonsol.app.bluetooth;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;

import com.robotkonsol.app.protocol.RobotCommand;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * HC-05 / HC-06 gibi Bluetooth Classic (SPP) modülleriyle RFCOMM bağlantısı kuran istemci.
 */
public class ClassicBluetoothClient implements RobotConnectionClient {

    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final long HEARTBEAT_INTERVAL_MS = 100L;
    private static final long[] AUTO_RECONNECT_DELAYS_MS = { 300L, 600L, 900L, 1200L, 1600L, 2000L };

    private final BluetoothAdapter adapter;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger generation = new AtomicInteger(0);
    private final RobotCommandState commandState = new RobotCommandState();

    private volatile ConnectionState currentState = ConnectionState.DISCONNECTED;
    private volatile String currentDeviceName = "";
    private volatile BluetoothDevice lastDevice;
    private volatile String lastDeviceName = "";
    private volatile boolean reachedConnected = false;
    private volatile boolean userDisconnected = false;
    private volatile int reconnectAttempt = 0;
    private volatile BluetoothSocket activeSocket;
    private volatile boolean writerRunning = false;
    private volatile Thread pendingCloseThread;
    private Thread writerThread;
    private Thread readerThread;
    private Runnable reconnectTask;

    public ClassicBluetoothClient(BluetoothAdapter adapter, Listener listener) {
        this.adapter = adapter;
        this.listener = listener;
    }

    @Override
    public ConnectionState getState() {
        return currentState;
    }

    @Override
    public String getConnectedDeviceName() {
        return currentDeviceName;
    }

    @Override
    @SuppressLint("MissingPermission")
    public void connect(BluetoothDevice device) {
        if (adapter == null || device == null) {
            notifyState(generation.get(), ConnectionState.DISCONNECTED, "", "Bluetooth cihazı seçilemedi.");
            return;
        }

        final int connGen = generation.incrementAndGet();
        cancelReconnectTask();
        stopCurrentSessionInternal(false);

        String resolvedName;
        try {
            String name = device.getName();
            resolvedName = (name != null && !name.trim().isEmpty()) ? name : device.getAddress();
        } catch (SecurityException e) {
            notifyState(connGen, ConnectionState.DISCONNECTED, "", "Bluetooth izni gerekli.");
            return;
        }

        lastDevice = device;
        lastDeviceName = resolvedName;
        reachedConnected = false;
        userDisconnected = false;
        reconnectAttempt = 0;

        startConnectAttempt(connGen, device, resolvedName);
    }

    @SuppressLint("MissingPermission")
    private void startConnectAttempt(int connGen, BluetoothDevice device, String resolvedName) {
        currentDeviceName = resolvedName;
        currentState = ConnectionState.CONNECTING;
        commandState.prepareForConnect();
        notifyState(connGen, ConnectionState.CONNECTING, resolvedName, null);

        Thread connectThread = new Thread(() -> {
            BluetoothSocket socket = null;
            try {
                Thread closing = pendingCloseThread;
                if (closing != null) {
                    try {
                        closing.join(500);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }

                if (generation.get() != connGen) {
                    return;
                }

                try {
                    adapter.cancelDiscovery();
                } catch (SecurityException ignored) {
                }

                socket = openSocketWithFallback(device);
                if (generation.get() != connGen) {
                    closeQuietly(socket);
                    return;
                }

                activeSocket = socket;
                OutputStream out = socket.getOutputStream();
                InputStream in = socket.getInputStream();

                out.write(RobotCommand.encodeDualPacket(0));
                out.flush();

                reachedConnected = true;
                reconnectAttempt = 0;
                startIoThreads(connGen, out, in);
                notifyState(connGen, ConnectionState.CONNECTED, resolvedName, null);
            } catch (IOException | SecurityException e) {
                closeQuietly(socket);
                handleConnectionFailure(
                    connGen,
                    "Robota bağlanılamadı. Modülün açık ve menzilde olduğundan emin olun."
                );
            }
        }, "RobotClassicConnect-" + connGen);
        connectThread.start();
    }

    @Override
    public void setCommandMask(int rawMask) {
        commandState.setDigital(rawMask);
    }

    @Override
    public void setAnalogCommand(int throttle, int steering) {
        commandState.setAnalog(throttle, steering);
    }

    @Override
    public void renameModule(String newName, RenameCallback callback) {
        final String cleanName = RobotCommand.sanitizeBluetoothName(newName);
        if (cleanName.isEmpty()) {
            mainHandler.post(() -> {
                if (callback != null) callback.onRenameFailed("Geçerli bir takım adı girin.");
            });
            return;
        }

        final BluetoothSocket socket = activeSocket;
        if (currentState != ConnectionState.CONNECTED || socket == null || !socket.isConnected()) {
            mainHandler.post(() -> {
                if (callback != null) callback.onRenameFailed("Ad değiştirmek için önce robota bağlanın.");
            });
            return;
        }

        final int newGen = generation.incrementAndGet();
        userDisconnected = true;
        reachedConnected = false;
        lastDevice = null;
        lastDeviceName = "";
        cancelReconnectTask();
        writerRunning = false;
        commandState.reset();
        if (writerThread != null) {
            writerThread.interrupt();
            writerThread = null;
        }
        if (readerThread != null) {
            readerThread.interrupt();
            readerThread = null;
        }
        activeSocket = null;
        currentDeviceName = "";

        Thread renameThread = new Thread(() -> {
            boolean sent = false;
            try {
                OutputStream out = socket.getOutputStream();
                out.write(RobotCommand.encodeRenamePacket(cleanName));
                out.flush();
                sent = true;
                Thread.sleep(160);
            } catch (IOException ignored) {
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                closeQuietly(socket);
            }

            notifyState(newGen, ConnectionState.DISCONNECTED, "", null);
            final boolean finalSent = sent;
            mainHandler.post(() -> {
                if (callback == null) return;
                if (finalSent) {
                    callback.onRenameSent(cleanName);
                } else {
                    callback.onRenameFailed("İsim değiştirme paketi modüle gönderilemedi.");
                }
            });
        }, "RobotClassicRename");
        pendingCloseThread = renameThread;
        renameThread.start();
    }

    @Override
    public void disconnect() {
        int newGen = generation.incrementAndGet();
        userDisconnected = true;
        reachedConnected = false;
        lastDevice = null;
        lastDeviceName = "";
        cancelReconnectTask();
        stopCurrentSessionInternal(true);
        currentDeviceName = "";
        notifyState(newGen, ConnectionState.DISCONNECTED, "", null);
    }

    @SuppressLint("MissingPermission")
    private BluetoothSocket openSocketWithFallback(BluetoothDevice device) throws IOException {
        BluetoothSocket primary = device.createRfcommSocketToServiceRecord(SPP_UUID);
        activeSocket = primary;
        try {
            primary.connect();
            return primary;
        } catch (IOException primaryEx) {
            closeQuietly(primary);
            BluetoothSocket fallback = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID);
            activeSocket = fallback;
            try {
                fallback.connect();
                return fallback;
            } catch (IOException fallbackEx) {
                closeQuietly(fallback);
                throw fallbackEx;
            }
        }
    }

    private void startIoThreads(int connGen, OutputStream out, InputStream in) {
        writerRunning = true;

        writerThread = new Thread(() -> {
            try {
                while (writerRunning && generation.get() == connGen) {
                    byte[] packetToSend;
                    synchronized (commandState) {
                        if (!commandState.isDirty()) {
                            commandState.wait(HEARTBEAT_INTERVAL_MS);
                        }
                        if (!writerRunning || generation.get() != connGen) {
                            break;
                        }
                        packetToSend = commandState.consumeNextPacket();
                    }
                    out.write(packetToSend);
                    out.flush();
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                handleUnexpectedDisconnect(connGen);
            }
        }, "RobotClassicWriter-" + connGen);
        writerThread.start();

        readerThread = new Thread(() -> {
            byte[] buffer = new byte[64];
            try {
                while (writerRunning && generation.get() == connGen) {
                    int read = in.read(buffer);
                    if (read == -1) {
                        handleUnexpectedDisconnect(connGen);
                        break;
                    }
                }
            } catch (IOException e) {
                handleUnexpectedDisconnect(connGen);
            }
        }, "RobotClassicReader-" + connGen);
        readerThread.start();
    }

    private void handleUnexpectedDisconnect(int connGen) {
        handleConnectionFailure(connGen, "Robot ile Bluetooth bağlantısı koptu.");
    }

    private void handleConnectionFailure(int connGen, String message) {
        BluetoothDevice retryDevice = lastDevice;
        if (!userDisconnected
            && reachedConnected
            && retryDevice != null
            && reconnectAttempt < AUTO_RECONNECT_DELAYS_MS.length) {
            if (generation.compareAndSet(connGen, connGen + 1)) {
                int nextGen = generation.get();
                stopCurrentSessionInternal(false);
                long delayMs = AUTO_RECONNECT_DELAYS_MS[reconnectAttempt++];
                String retryName = lastDeviceName != null ? lastDeviceName : "";
                currentDeviceName = retryName;
                currentState = ConnectionState.CONNECTING;
                notifyState(nextGen, ConnectionState.CONNECTING, retryName, null);
                cancelReconnectTask();
                reconnectTask = () -> {
                    if (generation.get() == nextGen && !userDisconnected && lastDevice != null) {
                        startConnectAttempt(nextGen, retryDevice, retryName);
                    }
                };
                mainHandler.postDelayed(reconnectTask, delayMs);
            }
            return;
        }
        failConnection(connGen, message);
    }

    private void failConnection(int connGen, String message) {
        if (generation.compareAndSet(connGen, connGen + 1)) {
            cancelReconnectTask();
            reachedConnected = false;
            lastDevice = null;
            lastDeviceName = "";
            stopCurrentSessionInternal(false);
            currentDeviceName = "";
            notifyState(generation.get(), ConnectionState.DISCONNECTED, "", message);
        }
    }

    private void cancelReconnectTask() {
        if (reconnectTask != null) {
            mainHandler.removeCallbacks(reconnectTask);
            reconnectTask = null;
        }
    }

    private void stopCurrentSessionInternal(boolean sendStopPacket) {
        writerRunning = false;
        commandState.reset();

        BluetoothSocket socket = activeSocket;
        activeSocket = null;

        if (sendStopPacket && socket != null && socket.isConnected()) {
            Thread stopSender = new Thread(() -> {
                try {
                    OutputStream out = socket.getOutputStream();
                    out.write(RobotCommand.encodeDualPacket(0));
                    out.flush();
                } catch (IOException ignored) {
                } finally {
                    closeQuietly(socket);
                }
            }, "RobotClassicStopClose");
            pendingCloseThread = stopSender;
            stopSender.start();
        } else {
            closeQuietly(socket);
        }

        if (writerThread != null) {
            writerThread.interrupt();
            writerThread = null;
        }
        if (readerThread != null) {
            readerThread.interrupt();
            readerThread = null;
        }
    }

    private void notifyState(int expectedGen, ConnectionState state, String deviceName, String errorMessage) {
        mainHandler.post(() -> {
            if (expectedGen != generation.get()) {
                return;
            }
            currentState = state;
            if (listener != null) {
                listener.onStateChanged(state, deviceName, errorMessage);
            }
        });
    }

    private static void closeQuietly(BluetoothSocket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }
}
