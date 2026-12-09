package com.robotkonsol.app.bluetooth;

import android.bluetooth.BluetoothDevice;

/**
 * Hem BLE (HM-10 / BT05) hem de Klasik (HC-05 / HC-06) istemcileri için ortak arayüz.
 */
public interface RobotConnectionClient {

    enum ConnectionState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED
    }

    interface Listener {
        void onStateChanged(ConnectionState state, String deviceName, String errorMessage);
    }

    interface RenameCallback {
        void onRenameSent(String cleanName);
        void onRenameFailed(String errorMessage);
    }

    ConnectionState getState();

    String getConnectedDeviceName();

    void connect(BluetoothDevice device);

    void setCommandMask(int rawMask);

    void setAnalogCommand(int throttle, int steering);

    void renameModule(String newName, RenameCallback callback);

    void disconnect();
}
