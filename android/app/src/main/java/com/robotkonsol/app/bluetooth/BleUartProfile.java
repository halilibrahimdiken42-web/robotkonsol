package com.robotkonsol.app.bluetooth;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * HM-10, BT05, MLT-BT05, AT-09 ve benzeri BLE UART modülleri için
 * GATT servis ve yazılabilir karakteristik seçim mantığı.
 */
public final class BleUartProfile {

    // Android BluetoothGattCharacteristic ile aynı bit bayrakları
    public static final int PROPERTY_WRITE_NO_RESPONSE = 0x04;
    public static final int PROPERTY_WRITE = 0x08;
    public static final int WRITE_TYPE_DEFAULT = 0x02;
    public static final int WRITE_TYPE_NO_RESPONSE = 0x01;

    public static final UUID HM10_SERVICE_UUID =
        UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb");
    public static final UUID HM10_CHAR_UUID =
        UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb");
    public static final UUID HM10_ALT_WRITE_CHAR_UUID =
        UUID.fromString("0000ffe2-0000-1000-8000-00805f9b34fb");

    public static final UUID NORDIC_SERVICE_UUID =
        UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e");
    public static final UUID NORDIC_RX_CHAR_UUID =
        UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");

    public static final UUID FFF0_SERVICE_UUID =
        UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb");
    public static final UUID FFF2_CHAR_UUID =
        UUID.fromString("0000fff2-0000-1000-8000-00805f9b34fb");
    public static final UUID FFF1_CHAR_UUID =
        UUID.fromString("0000fff1-0000-1000-8000-00805f9b34fb");

    public static final UUID ISSC_SERVICE_UUID =
        UUID.fromString("49535343-fe7d-4ae5-8fa9-9fafd205e455");
    public static final UUID ISSC_WRITE_CHAR_UUID =
        UUID.fromString("49535343-8841-43f4-a8d4-ecbe34729bb3");

    private static final UUID GAP_SERVICE_UUID =
        UUID.fromString("00001800-0000-1000-8000-00805f9b34fb");
    private static final UUID GATT_SERVICE_UUID =
        UUID.fromString("00001801-0000-1000-8000-00805f9b34fb");
    private static final UUID DEVICE_INFO_SERVICE_UUID =
        UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb");
    private static final UUID BATTERY_SERVICE_UUID =
        UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");

    public static final class CharacteristicCandidate {
        public final UUID serviceUuid;
        public final UUID characteristicUuid;
        public final int properties;

        public CharacteristicCandidate(UUID serviceUuid, UUID characteristicUuid, int properties) {
            this.serviceUuid = serviceUuid;
            this.characteristicUuid = characteristicUuid;
            this.properties = properties;
        }
    }

    private BleUartProfile() {
    }

    /**
     * Aday karakteristikler arasından seri veri gönderimine en uygun olanı seçer.
     */
    public static CharacteristicCandidate selectWritableCharacteristic(List<CharacteristicCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }

        // 1. Öncelik: HM-10 / BT05 FFE0 -> FFE1 veya FFE2
        CharacteristicCandidate match = findExact(candidates, HM10_SERVICE_UUID, HM10_CHAR_UUID);
        if (match != null) return match;

        match = findExact(candidates, HM10_SERVICE_UUID, HM10_ALT_WRITE_CHAR_UUID);
        if (match != null) return match;

        match = findAnyWritableInService(candidates, HM10_SERVICE_UUID);
        if (match != null) return match;

        // 2. Öncelik: Nordic UART
        match = findExact(candidates, NORDIC_SERVICE_UUID, NORDIC_RX_CHAR_UUID);
        if (match != null) return match;

        // 3. Öncelik: FFF0 -> FFF2 / FFF1
        match = findExact(candidates, FFF0_SERVICE_UUID, FFF2_CHAR_UUID);
        if (match != null) return match;

        match = findExact(candidates, FFF0_SERVICE_UUID, FFF1_CHAR_UUID);
        if (match != null) return match;

        // 4. Öncelik: ISSC Transparent UART
        match = findExact(candidates, ISSC_SERVICE_UUID, ISSC_WRITE_CHAR_UUID);
        if (match != null) return match;

        // 5. Yedek: Standart sistem servisleri dışındaki ilk yazılabilir karakteristik
        for (CharacteristicCandidate c : candidates) {
            if (!isIgnoredStandardService(c.serviceUuid) && isWritable(c.properties)) {
                return c;
            }
        }
        return null;
    }

    public static int selectWriteType(int properties) {
        if ((properties & PROPERTY_WRITE_NO_RESPONSE) != 0) {
            return WRITE_TYPE_NO_RESPONSE;
        }
        if ((properties & PROPERTY_WRITE) != 0) {
            return WRITE_TYPE_DEFAULT;
        }
        return -1;
    }

    public static boolean isWritable(int properties) {
        return selectWriteType(properties) != -1;
    }

    public static boolean isKnownUartService(UUID serviceUuid) {
        if (serviceUuid == null) {
            return false;
        }
        return HM10_SERVICE_UUID.equals(serviceUuid)
            || NORDIC_SERVICE_UUID.equals(serviceUuid)
            || FFF0_SERVICE_UUID.equals(serviceUuid)
            || ISSC_SERVICE_UUID.equals(serviceUuid);
    }

    public static boolean isLikelyBleRobotName(String name) {
        if (name == null) {
            return false;
        }
        String upper = name.trim().toUpperCase(Locale.ROOT);
        return upper.contains("BT05")
            || upper.contains("HM-10")
            || upper.contains("HM10")
            || upper.contains("HMSOFT")
            || upper.contains("MLT-BT")
            || upper.contains("AT-09")
            || upper.contains("JDY")
            || upper.contains("HC-08")
            || upper.contains("HC08")
            || upper.contains("HC-05")
            || upper.contains("HC-06")
            || upper.contains("ROBOT")
            || upper.contains("ARDUINO")
            || upper.contains("DABBLE");
    }

    public static boolean isIgnoredStandardService(UUID serviceUuid) {
        if (serviceUuid == null) {
            return true;
        }
        return GAP_SERVICE_UUID.equals(serviceUuid)
            || GATT_SERVICE_UUID.equals(serviceUuid)
            || DEVICE_INFO_SERVICE_UUID.equals(serviceUuid)
            || BATTERY_SERVICE_UUID.equals(serviceUuid);
    }

    private static CharacteristicCandidate findExact(
        List<CharacteristicCandidate> candidates,
        UUID serviceUuid,
        UUID charUuid
    ) {
        for (CharacteristicCandidate c : candidates) {
            if (serviceUuid.equals(c.serviceUuid)
                && charUuid.equals(c.characteristicUuid)
                && isWritable(c.properties)) {
                return c;
            }
        }
        return null;
    }

    private static CharacteristicCandidate findAnyWritableInService(
        List<CharacteristicCandidate> candidates,
        UUID serviceUuid
    ) {
        for (CharacteristicCandidate c : candidates) {
            if (serviceUuid.equals(c.serviceUuid) && isWritable(c.properties)) {
                return c;
            }
        }
        return null;
    }
}
