package com.robotkonsol.app.protocol;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class RobotCommandTest {

    @Test
    public void toMask_encodesAllValidSingleAndCombinedDirections() {
        assertEquals(0x00, RobotCommand.toMask(false, false, false, false));
        assertEquals(RobotCommand.BIT_UP, RobotCommand.toMask(true, false, false, false));
        assertEquals(RobotCommand.BIT_DOWN, RobotCommand.toMask(false, true, false, false));
        assertEquals(RobotCommand.BIT_LEFT, RobotCommand.toMask(false, false, true, false));
        assertEquals(RobotCommand.BIT_RIGHT, RobotCommand.toMask(false, false, false, true));

        assertEquals(
            RobotCommand.BIT_UP | RobotCommand.BIT_LEFT,
            RobotCommand.toMask(true, false, true, false)
        );
        assertEquals(
            RobotCommand.BIT_UP | RobotCommand.BIT_RIGHT,
            RobotCommand.toMask(true, false, false, true)
        );
        assertEquals(
            RobotCommand.BIT_DOWN | RobotCommand.BIT_LEFT,
            RobotCommand.toMask(false, true, true, false)
        );
        assertEquals(
            RobotCommand.BIT_DOWN | RobotCommand.BIT_RIGHT,
            RobotCommand.toMask(false, true, false, true)
        );
    }

    @Test
    public void toMask_cancelsConflictingOppositesOnSameAxis() {
        assertEquals(0x00, RobotCommand.toMask(true, true, false, false));
        assertEquals(0x00, RobotCommand.toMask(false, false, true, true));
        assertEquals(RobotCommand.BIT_LEFT, RobotCommand.toMask(true, true, true, false));
        assertEquals(RobotCommand.BIT_UP, RobotCommand.toMask(true, false, true, true));
    }

    @Test
    public void sanitizeMask_clearsUpperBitsAndConflictingOpposites() {
        assertEquals(RobotCommand.BIT_UP | RobotCommand.BIT_RIGHT, RobotCommand.sanitizeMask(0xF9));
        assertEquals(0x00, RobotCommand.sanitizeMask(0xFF));
        assertEquals(RobotCommand.BIT_DOWN, RobotCommand.sanitizeMask(0x0E));
    }

    @Test
    public void encodePacket_producesValidSyncAndChecksumWithoutHeaderCollision() {
        for (int mask = 0; mask <= 0x0F; mask++) {
            int clean = RobotCommand.sanitizeMask(mask);
            byte[] packet = RobotCommand.encodePacket(mask);

            assertEquals(3, packet.length);
            assertEquals(RobotCommand.PACKET_HEADER, packet[0]);
            assertEquals((byte) clean, packet[1]);
            assertEquals((byte) (clean ^ RobotCommand.PACKET_KEY), packet[2]);

            assertNotEquals(RobotCommand.PACKET_HEADER, packet[1]);
            assertNotEquals(RobotCommand.PACKET_HEADER, packet[2]);
            assertNotEquals(RobotCommand.ANALOG_HEADER, packet[1]);
            assertNotEquals(RobotCommand.ANALOG_HEADER, packet[2]);
            assertNotEquals(RobotCommand.DABBLE_START_OF_FRAME, packet[0]);
            assertNotEquals(RobotCommand.DABBLE_START_OF_FRAME, packet[1]);
            assertNotEquals(RobotCommand.DABBLE_START_OF_FRAME, packet[2]);
        }

        assertArrayEquals(
            new byte[] { (byte) 0xAA, 0x05, 0x5F },
            RobotCommand.encodePacket(RobotCommand.BIT_UP | RobotCommand.BIT_LEFT)
        );
    }

    @Test
    public void encodeAnalogPacket_clampsRangesAndNeverCollidesWithHeaders() {
        // Merkez (0, 0) -> [0xAB, 60, 60, (60^60^0x35)&0x7F = 0x35]
        assertArrayEquals(
            new byte[] { (byte) 0xAB, 60, 60, 0x35 },
            RobotCommand.encodeAnalogPacket(0, 0)
        );

        // Sınır dışına taşan değerler [-60, +60] aralığına sabitlenmeli
        assertArrayEquals(
            RobotCommand.encodeAnalogPacket(-60, 60),
            RobotCommand.encodeAnalogPacket(-250, 999)
        );

        // Tüm olası gaz ve yön kombinasyonlarında hiçbir veri baytı başlıklarla çakışmamalı
        for (int t = -60; t <= 60; t++) {
            for (int s = -60; s <= 60; s++) {
                byte[] pkt = RobotCommand.encodeAnalogPacket(t, s);
                assertEquals(4, pkt.length);
                assertEquals(RobotCommand.ANALOG_HEADER, pkt[0]);
                for (int i = 1; i < 4; i++) {
                    assertNotEquals(RobotCommand.PACKET_HEADER, pkt[i]);
                    assertNotEquals(RobotCommand.ANALOG_HEADER, pkt[i]);
                    assertNotEquals(RobotCommand.DABBLE_START_OF_FRAME, pkt[i]);
                }
            }
        }
    }

    @Test
    public void encodeDabbleGamePadPacket_mapsUpDownSquareCircleWithoutHeaderCollision() {
        assertArrayEquals(
            new byte[] { (byte) 0xFF, 0x01, 0x01, 0x01, 0x02, 0x00, 0x00, 0x00 },
            RobotCommand.encodeDabbleGamePadPacket(0)
        );

        assertArrayEquals(
            new byte[] { (byte) 0xFF, 0x01, 0x01, 0x01, 0x02, 0x20, 0x01, 0x00 },
            RobotCommand.encodeDabbleGamePadPacket(RobotCommand.BIT_UP | RobotCommand.BIT_LEFT)
        );

        assertArrayEquals(
            new byte[] { (byte) 0xFF, 0x01, 0x01, 0x01, 0x02, 0x08, 0x02, 0x00 },
            RobotCommand.encodeDabbleGamePadPacket(RobotCommand.BIT_DOWN | RobotCommand.BIT_RIGHT)
        );

        for (int mask = 0; mask <= 0x0F; mask++) {
            byte[] dabble = RobotCommand.encodeDabbleGamePadPacket(mask);
            for (byte b : dabble) {
                assertNotEquals(RobotCommand.PACKET_HEADER, b);
                assertNotEquals(RobotCommand.ANALOG_HEADER, b);
            }
        }
    }

    @Test
    public void encodeDualAndAnalogDualPackets_combineFramesCleanly() {
        byte[] combined = RobotCommand.encodeDualPacket(RobotCommand.BIT_UP | RobotCommand.BIT_RIGHT);
        assertArrayEquals(
            new byte[] {
                (byte) 0xAA, 0x09, 0x53,
                (byte) 0xFF, 0x01, 0x01, 0x01, 0x02, 0x08, 0x01, 0x00
            },
            combined
        );

        byte[] analogCombined = RobotCommand.encodeAnalogDualPacket(30, -60);
        assertEquals(12, analogCombined.length);
        assertEquals(RobotCommand.ANALOG_HEADER, analogCombined[0]);
        assertEquals(RobotCommand.DABBLE_START_OF_FRAME, analogCombined[4]);
    }

    @Test
    public void describeActionAndAnalogTurkish_formatsAllDrivingModes() {
        assertEquals("DUR", RobotCommand.describeActionTurkish(0));
        assertEquals("İLERİ", RobotCommand.describeActionTurkish(RobotCommand.BIT_UP));
        assertEquals("GERİ", RobotCommand.describeActionTurkish(RobotCommand.BIT_DOWN));
        assertEquals("SOLA DÖN", RobotCommand.describeActionTurkish(RobotCommand.BIT_LEFT));
        assertEquals("SAĞA DÖN", RobotCommand.describeActionTurkish(RobotCommand.BIT_RIGHT));
        assertEquals("İLERİ + SOL", RobotCommand.describeActionTurkish(RobotCommand.BIT_UP | RobotCommand.BIT_LEFT));
        assertEquals("İLERİ + SAĞ", RobotCommand.describeActionTurkish(RobotCommand.BIT_UP | RobotCommand.BIT_RIGHT));
        assertEquals("GERİ + SOL", RobotCommand.describeActionTurkish(RobotCommand.BIT_DOWN | RobotCommand.BIT_LEFT));
        assertEquals("GERİ + SAĞ", RobotCommand.describeActionTurkish(RobotCommand.BIT_DOWN | RobotCommand.BIT_RIGHT));

        assertEquals("DUR", RobotCommand.describeAnalogTurkish(0, 0));
        assertEquals("%100 İLERİ", RobotCommand.describeAnalogTurkish(60, 0));
        assertEquals("%50 GERİ + SOL", RobotCommand.describeAnalogTurkish(-30, -45));
        assertEquals("%100 SAĞ", RobotCommand.describeAnalogTurkish(0, 60));
    }

    @Test
    public void sanitizeBluetoothName_mapsTurkishAndTruncatesTo12AsciiChars() {
        assertEquals("Cinar_Guclu", RobotCommand.sanitizeBluetoothName("Çınar Güçlü Şahin"));
        assertEquals("TAKIM-01", RobotCommand.sanitizeBluetoothName("  TAKIM-01!@#=  "));
        assertEquals("", RobotCommand.sanitizeBluetoothName("   ===   "));
    }

    @Test
    public void encodeRenamePacket_buildsValidChecksumWithoutHeaderCollisions() {
        byte[] packet = RobotCommand.encodeRenamePacket("ROBO_1");
        assertEquals(9, packet.length);
        assertEquals(RobotCommand.RENAME_HEADER, packet[0]);
        assertEquals(6, packet[1]);
        assertEquals((byte) 'R', packet[2]);
        assertEquals((byte) '1', packet[7]);

        int expectedChk = 6 ^ (RobotCommand.RENAME_KEY & 0xFF);
        for (int i = 2; i < 8; i++) {
            expectedChk ^= (packet[i] & 0xFF);
        }
        assertEquals((byte) (expectedChk & 0x7F), packet[8]);

        for (int i = 1; i < packet.length; i++) {
            assertNotEquals(RobotCommand.PACKET_HEADER, packet[i]);
            assertNotEquals(RobotCommand.ANALOG_HEADER, packet[i]);
            assertNotEquals(RobotCommand.RENAME_HEADER, packet[i]);
            assertNotEquals(RobotCommand.DABBLE_START_OF_FRAME, packet[i]);
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void encodeRenamePacket_rejectsEmptySanitizedName() {
        RobotCommand.encodeRenamePacket("   @@@   ");
    }
}
