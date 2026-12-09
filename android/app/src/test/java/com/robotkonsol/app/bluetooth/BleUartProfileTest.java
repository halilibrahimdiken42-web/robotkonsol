package com.robotkonsol.app.bluetooth;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BleUartProfileTest {

    private static final UUID GAP = UUID.fromString("00001800-0000-1000-8000-00805f9b34fb");
    private static final UUID GAP_NAME = UUID.fromString("00002a00-0000-1000-8000-00805f9b34fb");
    private static final UUID CUSTOM_SVC = UUID.fromString("12345678-0000-1000-8000-00805f9b34fb");
    private static final UUID CUSTOM_CHAR = UUID.fromString("12345679-0000-1000-8000-00805f9b34fb");

    @Test
    public void selectWritableCharacteristic_prefersHm10Ffe1OverOtherServices() {
        BleUartProfile.CharacteristicCandidate gap = new BleUartProfile.CharacteristicCandidate(
            GAP,
            GAP_NAME,
            BleUartProfile.PROPERTY_WRITE
        );
        BleUartProfile.CharacteristicCandidate custom = new BleUartProfile.CharacteristicCandidate(
            CUSTOM_SVC,
            CUSTOM_CHAR,
            BleUartProfile.PROPERTY_WRITE_NO_RESPONSE
        );
        BleUartProfile.CharacteristicCandidate hm10 = new BleUartProfile.CharacteristicCandidate(
            BleUartProfile.HM10_SERVICE_UUID,
            BleUartProfile.HM10_CHAR_UUID,
            BleUartProfile.PROPERTY_WRITE | BleUartProfile.PROPERTY_WRITE_NO_RESPONSE
        );

        BleUartProfile.CharacteristicCandidate selected =
            BleUartProfile.selectWritableCharacteristic(Arrays.asList(gap, custom, hm10));

        assertNotNull(selected);
        assertEquals(BleUartProfile.HM10_SERVICE_UUID, selected.serviceUuid);
        assertEquals(BleUartProfile.HM10_CHAR_UUID, selected.characteristicUuid);
    }

    @Test
    public void selectWritableCharacteristic_supportsNordicAndCustomFallback() {
        BleUartProfile.CharacteristicCandidate nordic = new BleUartProfile.CharacteristicCandidate(
            BleUartProfile.NORDIC_SERVICE_UUID,
            BleUartProfile.NORDIC_RX_CHAR_UUID,
            BleUartProfile.PROPERTY_WRITE
        );
        BleUartProfile.CharacteristicCandidate selectedNordic =
            BleUartProfile.selectWritableCharacteristic(Collections.singletonList(nordic));
        assertNotNull(selectedNordic);
        assertEquals(BleUartProfile.NORDIC_RX_CHAR_UUID, selectedNordic.characteristicUuid);

        BleUartProfile.CharacteristicCandidate custom = new BleUartProfile.CharacteristicCandidate(
            CUSTOM_SVC,
            CUSTOM_CHAR,
            BleUartProfile.PROPERTY_WRITE_NO_RESPONSE
        );
        BleUartProfile.CharacteristicCandidate selectedCustom =
            BleUartProfile.selectWritableCharacteristic(Collections.singletonList(custom));
        assertNotNull(selectedCustom);
        assertEquals(CUSTOM_CHAR, selectedCustom.characteristicUuid);
    }

    @Test
    public void selectWritableCharacteristic_ignoresStandardGapOnlyDevices() {
        BleUartProfile.CharacteristicCandidate gap = new BleUartProfile.CharacteristicCandidate(
            GAP,
            GAP_NAME,
            BleUartProfile.PROPERTY_WRITE
        );
        assertNull(BleUartProfile.selectWritableCharacteristic(Collections.singletonList(gap)));
    }

    @Test
    public void selectWriteType_prefersWriteNoResponseForLowLatency() {
        assertEquals(
            BleUartProfile.WRITE_TYPE_NO_RESPONSE,
            BleUartProfile.selectWriteType(
                BleUartProfile.PROPERTY_WRITE | BleUartProfile.PROPERTY_WRITE_NO_RESPONSE
            )
        );
        assertEquals(
            BleUartProfile.WRITE_TYPE_DEFAULT,
            BleUartProfile.selectWriteType(BleUartProfile.PROPERTY_WRITE)
        );
        assertEquals(-1, BleUartProfile.selectWriteType(0));
    }

    @Test
    public void isLikelyBleRobotName_recognizesBt05AndHm10Modules() {
        assertTrue(BleUartProfile.isLikelyBleRobotName("BT05"));
        assertTrue(BleUartProfile.isLikelyBleRobotName("HMSoft"));
        assertTrue(BleUartProfile.isLikelyBleRobotName("HM-10-Robot"));
        assertTrue(BleUartProfile.isLikelyBleRobotName("MLT-BT05"));
        assertFalse(BleUartProfile.isLikelyBleRobotName("KÜBRAERMAN"));
        assertFalse(BleUartProfile.isLikelyBleRobotName(""));
    }
}
