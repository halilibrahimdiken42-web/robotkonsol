package com.robotkonsol.app.bluetooth;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.robotkonsol.app.protocol.RobotCommand;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * HM-10 / BT05 / AT-09 gibi BLE (Bluetooth Low Energy) UART modüllerine
 * doğrudan BluetoothGatt üzerinden bağlanan ve komutları gönderen istemci.
 */
public class BleBluetoothClient implements RobotConnectionClient {

    private static final String TAG = "RobotKonsolBLE";
    private static final long CONNECT_TIMEOUT_MS = 10_000L;
    private static final long RECONNECT_TIMEOUT_MS = 3_500L;
    private static final long HEARTBEAT_INTERVAL_MS = 100L;
    private static final long MIN_WRITE_INTERVAL_MS = 50L;
    private static final long STOP_MIN_INTERVAL_MS = 15L;
    private static final long WRITE_ACK_TIMEOUT_MS = 140L;
    private static final long[] AUTO_RECONNECT_DELAYS_MS = { 250L, 450L, 650L, 850L, 1100L, 1400L, 1800L, 2200L };

    private final Context appContext;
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
    private volatile int noResponseFailures = 0;

    private volatile BluetoothGatt activeGatt;
    private volatile BluetoothGattCharacteristic txCharacteristic;
    private volatile int txWriteType = BleUartProfile.WRITE_TYPE_NO_RESPONSE;
    private volatile boolean writerRunning = false;
    private volatile Thread pendingCloseThread;
    private Thread writerThread;

    private boolean writeInFlight = false;
    private boolean loggedFirstWrite = false;
    private Runnable connectTimeoutTask;
    private Runnable reconnectTask;

    public BleBluetoothClient(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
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
        if (device == null) {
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
        noResponseFailures = 0;

        startConnectAttempt(connGen, device, resolvedName);
    }

    @SuppressLint("MissingPermission")
    private void startConnectAttempt(int connGen, BluetoothDevice device, String resolvedName) {
        currentDeviceName = resolvedName;
        loggedFirstWrite = false;
        synchronized (commandState) {
            commandState.prepareForConnect();
            writeInFlight = false;
        }
        currentState = ConnectionState.CONNECTING;
        notifyState(connGen, ConnectionState.CONNECTING, resolvedName, null);

        scheduleConnectTimeout(connGen, reconnectAttempt > 0 ? RECONNECT_TIMEOUT_MS : CONNECT_TIMEOUT_MS);

        Thread starter = new Thread(() -> {
            Thread closing = pendingCloseThread;
            if (closing != null) {
                try {
                    closing.join(400);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            if (generation.get() != connGen) {
                return;
            }

            try {
                Log.i(TAG, "connectGatt starting for " + resolvedName + " (" + device.getAddress() + ")");
                BluetoothGatt gatt = device.connectGatt(
                    appContext,
                    false,
                    createGattCallback(connGen, resolvedName),
                    BluetoothDevice.TRANSPORT_LE
                );
                if (gatt == null) {
                    handleConnectionFailure(connGen, "BLE bağlantısı başlatılamadı.");
                    return;
                }
                if (generation.get() != connGen) {
                    closeGattQuietly(gatt);
                    return;
                }
                activeGatt = gatt;
            } catch (SecurityException e) {
                failConnection(connGen, "Bluetooth izni gerekli.");
            }
        }, "RobotBleStarter-" + connGen);
        starter.start();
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

        final BluetoothGatt gatt = activeGatt;
        final BluetoothGattCharacteristic ch = txCharacteristic;
        final int writeType = txWriteType;
        if (currentState != ConnectionState.CONNECTED || gatt == null || ch == null) {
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
        cancelConnectTimeout();
        writerRunning = false;
        synchronized (commandState) {
            writeInFlight = false;
            commandState.reset();
        }
        if (writerThread != null) {
            writerThread.interrupt();
            writerThread = null;
        }
        activeGatt = null;
        txCharacteristic = null;
        currentDeviceName = "";

        Thread renameThread = new Thread(() -> {
            byte[] packet = RobotCommand.encodeRenamePacket(cleanName);
            boolean sent = false;
            for (int attempt = 0; attempt < 4 && !sent; attempt++) {
                if (attempt > 0) {
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                sent = writePacket(gatt, ch, writeType, packet);
            }

            if (sent) {
                try {
                    Thread.sleep(180);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            closeGattQuietly(gatt);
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
        }, "RobotBleRename");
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

    private BluetoothGattCallback createGattCallback(int connGen, String deviceName) {
        return new BluetoothGattCallback() {
            @Override
            @SuppressLint("MissingPermission")
            public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
                Log.i(TAG, "onConnectionStateChange status=" + status + " newState=" + newState);
                if (generation.get() != connGen) {
                    closeGattQuietly(gatt);
                    return;
                }

                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    try {
                        boolean started = gatt.discoverServices();
                        if (!started) {
                            handleConnectionFailure(connGen, "Modül servisleri okunamadı.");
                        }
                    } catch (SecurityException e) {
                        failConnection(connGen, "Bluetooth izni gerekli.");
                    }
                    return;
                }

                if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    boolean wasConnected = currentState == ConnectionState.CONNECTED;
                    String message = wasConnected
                        ? "Robot ile BLE bağlantısı koptu."
                        : "HM-10 / BT05 modülüne bağlanılamadı. Modülün açık ve menzilde olduğundan emin olun.";
                    handleConnectionFailure(connGen, message);
                }
            }

            @Override
            @SuppressLint("MissingPermission")
            public void onServicesDiscovered(BluetoothGatt gatt, int status) {
                Log.i(TAG, "onServicesDiscovered status=" + status);
                if (generation.get() != connGen) {
                    closeGattQuietly(gatt);
                    return;
                }
                cancelConnectTimeout();

                if (status != BluetoothGatt.GATT_SUCCESS) {
                    handleConnectionFailure(connGen, "Modül servisleri keşfedilemedi.");
                    return;
                }

                BluetoothGattCharacteristic resolvedChar = resolveUartCharacteristic(gatt);
                if (resolvedChar == null) {
                    failConnection(connGen, "Bu cihazda HM-10 / BT05 seri portu (FFE1) bulunamadı.");
                    return;
                }

                int props = resolvedChar.getProperties();
                if ((props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                    try {
                        gatt.setCharacteristicNotification(resolvedChar, true);
                    } catch (SecurityException ignored) {
                    }
                }

                try {
                    gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
                } catch (SecurityException ignored) {
                }

                txCharacteristic = resolvedChar;
                txWriteType = BleUartProfile.selectWriteType(props);
                reachedConnected = true;
                reconnectAttempt = 0;
                noResponseFailures = 0;
                Log.i(
                    TAG,
                    "Selected TX char=" + resolvedChar.getUuid()
                        + " props=0x" + Integer.toHexString(props)
                        + " writeType=" + txWriteType
                );

                startWriterThread(connGen, gatt, resolvedChar);
                notifyState(connGen, ConnectionState.CONNECTED, deviceName, null);
            }

            @Override
            public void onCharacteristicWrite(
                BluetoothGatt gatt,
                BluetoothGattCharacteristic characteristic,
                int status
            ) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    Log.w(TAG, "onCharacteristicWrite failed status=" + status + " writeType=" + txWriteType);
                    fallbackWriteTypeIfSupported(characteristic);
                } else {
                    noResponseFailures = 0;
                    if (!loggedFirstWrite) {
                        loggedFirstWrite = true;
                        Log.i(TAG, "onCharacteristicWrite SUCCESS writeType=" + txWriteType);
                    }
                }
                synchronized (commandState) {
                    writeInFlight = false;
                    commandState.notifyAll();
                }
            }
        };
    }

    private BluetoothGattCharacteristic resolveUartCharacteristic(BluetoothGatt gatt) {
        List<BluetoothGattService> services = gatt.getServices();
        if (services == null || services.isEmpty()) {
            return null;
        }

        List<BleUartProfile.CharacteristicCandidate> candidates = new ArrayList<>();
        for (BluetoothGattService service : services) {
            List<BluetoothGattCharacteristic> chars = service.getCharacteristics();
            if (chars == null) continue;
            for (BluetoothGattCharacteristic ch : chars) {
                Log.i(
                    TAG,
                    "Discovered service=" + service.getUuid()
                        + " char=" + ch.getUuid()
                        + " props=0x" + Integer.toHexString(ch.getProperties())
                );
                candidates.add(new BleUartProfile.CharacteristicCandidate(
                    service.getUuid(),
                    ch.getUuid(),
                    ch.getProperties()
                ));
            }
        }

        BleUartProfile.CharacteristicCandidate selected = BleUartProfile.selectWritableCharacteristic(candidates);
        if (selected == null) {
            return null;
        }

        BluetoothGattService service = gatt.getService(selected.serviceUuid);
        return service != null ? service.getCharacteristic(selected.characteristicUuid) : null;
    }

    private void startWriterThread(
        int connGen,
        BluetoothGatt gatt,
        BluetoothGattCharacteristic characteristic
    ) {
        writerRunning = true;
        writerThread = new Thread(() -> {
            long lastWriteTimeMs = 0L;
            boolean prevSentStop = true;
            int stopRepeatPending = 0;
            try {
                while (writerRunning && generation.get() == connGen) {
                    byte[] packet;
                    boolean isStop;
                    synchronized (commandState) {
                        while (writeInFlight && writerRunning && generation.get() == connGen) {
                            commandState.wait(WRITE_ACK_TIMEOUT_MS);
                            writeInFlight = false;
                        }
                        if (!writerRunning || generation.get() != connGen) {
                            break;
                        }
                        if (!commandState.isDirty()) {
                            commandState.wait(HEARTBEAT_INTERVAL_MS);
                        }
                        if (!writerRunning || generation.get() != connGen) {
                            break;
                        }

                        // HM-10 (9600 baud) UART tampon taşmasını önlemek için gönderim aralığı sınırı
                        isStop = commandState.isStopState();
                        long minGap = isStop ? STOP_MIN_INTERVAL_MS : MIN_WRITE_INTERVAL_MS;
                        long elapsed = SystemClock.elapsedRealtime() - lastWriteTimeMs;
                        if (elapsed < minGap) {
                            commandState.wait(minGap - elapsed);
                            continue;
                        }

                        packet = commandState.consumeNextPacket();
                        writeInFlight = true;
                    }

                    boolean queued = writePacket(gatt, characteristic, txWriteType, packet);
                    lastWriteTimeMs = SystemClock.elapsedRealtime();
                    if (queued) {
                        if (!prevSentStop && isStop) {
                            stopRepeatPending = 1;
                        } else if (!isStop) {
                            stopRepeatPending = 0;
                        }
                        prevSentStop = isStop;
                        synchronized (commandState) {
                            if (isStop && stopRepeatPending > 0 && !commandState.isDirty() && commandState.isStopState()) {
                                stopRepeatPending--;
                                commandState.markDirty();
                            }
                        }
                    } else {
                        fallbackWriteTypeIfSupported(characteristic);
                        synchronized (commandState) {
                            writeInFlight = false;
                            commandState.markDirty();
                        }
                        Thread.sleep(25);
                    }
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }, "RobotBleWriter-" + connGen);
        writerThread.start();
    }

    private void fallbackWriteTypeIfSupported(BluetoothGattCharacteristic characteristic) {
        if (characteristic == null) {
            return;
        }
        int props = characteristic.getProperties();
        if (txWriteType == BleUartProfile.WRITE_TYPE_NO_RESPONSE
            && (props & BleUartProfile.PROPERTY_WRITE) != 0) {
            if (++noResponseFailures >= 3) {
                txWriteType = BleUartProfile.WRITE_TYPE_DEFAULT;
                Log.i(TAG, "Switched BLE writeType to WRITE_TYPE_DEFAULT after repeated failures");
            }
        } else if (txWriteType == BleUartProfile.WRITE_TYPE_DEFAULT
            && (props & BleUartProfile.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            txWriteType = BleUartProfile.WRITE_TYPE_NO_RESPONSE;
            noResponseFailures = 0;
            Log.i(TAG, "Switched BLE writeType to WRITE_TYPE_NO_RESPONSE");
        }
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private boolean writePacket(
        BluetoothGatt gatt,
        BluetoothGattCharacteristic characteristic,
        int writeType,
        byte[] packet
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                int code = gatt.writeCharacteristic(characteristic, packet, writeType);
                if (code != BluetoothStatusCodes.SUCCESS) {
                    Log.w(TAG, "writeCharacteristic returned code=" + code + " writeType=" + writeType);
                }
                return code == BluetoothStatusCodes.SUCCESS;
            }
            characteristic.setWriteType(writeType);
            characteristic.setValue(packet);
            boolean ok = gatt.writeCharacteristic(characteristic);
            if (!ok) {
                Log.w(TAG, "legacy writeCharacteristic returned false writeType=" + writeType);
            }
            return ok;
        } catch (SecurityException | IllegalStateException e) {
            Log.w(TAG, "writePacket exception: " + e.getMessage());
            return false;
        }
    }

    private void scheduleConnectTimeout(int connGen, long timeoutMs) {
        cancelConnectTimeout();
        connectTimeoutTask = () -> {
            if (generation.get() == connGen && currentState == ConnectionState.CONNECTING) {
                handleConnectionFailure(connGen, "Bağlantı zaman aşımına uğradı. Robotun açık olduğundan emin olun.");
            }
        };
        mainHandler.postDelayed(connectTimeoutTask, timeoutMs);
    }

    private void cancelConnectTimeout() {
        if (connectTimeoutTask != null) {
            mainHandler.removeCallbacks(connectTimeoutTask);
            connectTimeoutTask = null;
        }
    }

    private void cancelReconnectTask() {
        if (reconnectTask != null) {
            mainHandler.removeCallbacks(reconnectTask);
            reconnectTask = null;
        }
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
                Log.i(TAG, "Scheduling BLE auto-reconnect attempt " + reconnectAttempt + " in " + delayMs + "ms");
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

    private void stopCurrentSessionInternal(boolean sendStopPacket) {
        cancelConnectTimeout();
        writerRunning = false;
        synchronized (commandState) {
            writeInFlight = false;
            commandState.reset();
        }

        if (writerThread != null) {
            writerThread.interrupt();
            writerThread = null;
        }

        BluetoothGatt gatt = activeGatt;
        BluetoothGattCharacteristic ch = txCharacteristic;
        int writeType = txWriteType;
        activeGatt = null;
        txCharacteristic = null;

        if (sendStopPacket && gatt != null && ch != null) {
            Thread stopCloser = new Thread(() -> {
                writePacket(gatt, ch, writeType, RobotCommand.encodeDualPacket(0));
                try {
                    Thread.sleep(60);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                closeGattQuietly(gatt);
            }, "RobotBleStopClose");
            pendingCloseThread = stopCloser;
            stopCloser.start();
        } else {
            closeGattQuietly(gatt);
        }
    }

    @SuppressLint("MissingPermission")
    private static void closeGattQuietly(BluetoothGatt gatt) {
        if (gatt != null) {
            try {
                gatt.disconnect();
            } catch (Exception ignored) {
            }
            try {
                gatt.close();
            } catch (Exception ignored) {
            }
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
}
