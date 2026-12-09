package com.robotkonsol.app.bluetooth;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.Context;

/**
 * Seçilen taşıma türüne (BLE veya Classic) göre uygun Bluetooth istemcisini
 * yöneten birleşik bağlantı denetleyicisi.
 */
public class BluetoothRobotClient implements RobotConnectionClient {

    private final BleBluetoothClient bleClient;
    private final ClassicBluetoothClient classicClient;
    private final Listener listener;

    private volatile RobotConnectionClient activeClient;

    public BluetoothRobotClient(Context context, BluetoothAdapter adapter, Listener listener) {
        this.listener = listener;
        this.bleClient = new BleBluetoothClient(context, (state, deviceName, errorMessage) ->
            forwardState(getBleClient(), state, deviceName, errorMessage)
        );
        this.classicClient = new ClassicBluetoothClient(adapter, (state, deviceName, errorMessage) ->
            forwardState(getClassicClient(), state, deviceName, errorMessage)
        );
        this.activeClient = bleClient;
    }

    private BleBluetoothClient getBleClient() {
        return bleClient;
    }

    private ClassicBluetoothClient getClassicClient() {
        return classicClient;
    }

    private void forwardState(
        RobotConnectionClient source,
        ConnectionState state,
        String deviceName,
        String errorMessage
    ) {
        if (source == activeClient && listener != null) {
            listener.onStateChanged(state, deviceName, errorMessage);
        }
    }

    @Override
    public ConnectionState getState() {
        return activeClient != null ? activeClient.getState() : ConnectionState.DISCONNECTED;
    }

    @Override
    public String getConnectedDeviceName() {
        return activeClient != null ? activeClient.getConnectedDeviceName() : "";
    }

    @Override
    public void connect(BluetoothDevice device) {
        connect(device, inferTransport(device));
    }

    public void connect(BluetoothDevice device, RobotTransport transport) {
        RobotConnectionClient target = transport == RobotTransport.CLASSIC ? classicClient : bleClient;
        RobotConnectionClient other = transport == RobotTransport.CLASSIC ? bleClient : classicClient;

        activeClient = target;
        if (other.getState() != ConnectionState.DISCONNECTED) {
            other.disconnect();
        }
        target.connect(device);
    }

    @Override
    public void setCommandMask(int rawMask) {
        if (activeClient != null) {
            activeClient.setCommandMask(rawMask);
        }
    }

    @Override
    public void setAnalogCommand(int throttle, int steering) {
        if (activeClient != null) {
            activeClient.setAnalogCommand(throttle, steering);
        }
    }

    @Override
    public void renameModule(String newName, RenameCallback callback) {
        if (activeClient != null) {
            activeClient.renameModule(newName, callback);
        } else if (callback != null) {
            callback.onRenameFailed("Önce robota bağlanın.");
        }
    }

    @Override
    public void disconnect() {
        if (bleClient.getState() != ConnectionState.DISCONNECTED) {
            bleClient.disconnect();
        }
        if (classicClient.getState() != ConnectionState.DISCONNECTED) {
            classicClient.disconnect();
        }
    }

    @SuppressWarnings("MissingPermission")
    private static RobotTransport inferTransport(BluetoothDevice device) {
        if (device == null) {
            return RobotTransport.BLE;
        }
        try {
            if (device.getType() == BluetoothDevice.DEVICE_TYPE_CLASSIC) {
                return RobotTransport.CLASSIC;
            }
        } catch (SecurityException ignored) {
        }
        return RobotTransport.BLE;
    }
}
