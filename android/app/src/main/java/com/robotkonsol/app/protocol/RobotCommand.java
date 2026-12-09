package com.robotkonsol.app.protocol;

import java.nio.charset.StandardCharsets;

/**
 * Arduino ile haberleşmede kullanılan protokol ve komut maskeleme yardımcısı.
 *
 * Çakışmasız paket başlıkları:
 * - 0xAA: Dijital Tuş Modu (3 bayt)
 * - 0xAB: Analog Çift Joystick Modu (4 bayt)
 * - 0xAC: Bluetooth Modül Adı Değiştirme (3 + uzunluk bayt)
 * - 0xFF: Orijinal Dabble GamePad yedeği (8 bayt)
 */
public final class RobotCommand {

    public static final byte PACKET_HEADER = (byte) 0xAA;
    public static final byte PACKET_KEY = (byte) 0x5A;

    public static final byte ANALOG_HEADER = (byte) 0xAB;
    public static final byte ANALOG_KEY = (byte) 0x35;
    public static final int ANALOG_MAX_VALUE = 60;

    public static final byte RENAME_HEADER = (byte) 0xAC;
    public static final byte RENAME_KEY = (byte) 0x4D;
    public static final int MAX_RENAME_LENGTH = 12;

    public static final byte DABBLE_START_OF_FRAME = (byte) 0xFF;
    public static final byte DABBLE_GAMEPAD_ID = 0x01;
    public static final byte DABBLE_GAMEPAD_DIGITAL = 0x01;
    public static final byte DABBLE_END_OF_FRAME = 0x00;

    private static final int DABBLE_CIRCLE_BIT = 3; // Sağ
    private static final int DABBLE_SQUARE_BIT = 5; // Sol
    private static final int DABBLE_UP_BIT = 0;     // İleri
    private static final int DABBLE_DOWN_BIT = 1;   // Geri

    public static final int BIT_UP = 0x01;
    public static final int BIT_DOWN = 0x02;
    public static final int BIT_LEFT = 0x04;
    public static final int BIT_RIGHT = 0x08;

    private RobotCommand() {
    }

    public static int toMask(boolean up, boolean down, boolean left, boolean right) {
        int mask = 0;
        if (up != down) {
            if (up) {
                mask |= BIT_UP;
            } else {
                mask |= BIT_DOWN;
            }
        }
        if (left != right) {
            if (left) {
                mask |= BIT_LEFT;
            } else {
                mask |= BIT_RIGHT;
            }
        }
        return mask;
    }

    public static int sanitizeMask(int rawMask) {
        int mask = rawMask & 0x0F;
        if ((mask & BIT_UP) != 0 && (mask & BIT_DOWN) != 0) {
            mask &= ~(BIT_UP | BIT_DOWN);
        }
        if ((mask & BIT_LEFT) != 0 && (mask & BIT_RIGHT) != 0) {
            mask &= ~(BIT_LEFT | BIT_RIGHT);
        }
        return mask;
    }

    public static int clampAnalogAxis(int value) {
        if (value < -ANALOG_MAX_VALUE) {
            return -ANALOG_MAX_VALUE;
        }
        if (value > ANALOG_MAX_VALUE) {
            return ANALOG_MAX_VALUE;
        }
        return value;
    }

    /**
     * Takım adını HM-10 / BT05 AT komutlarıyla tam uyumlu ASCII biçimine temizler
     * (en fazla 12 karakter, yalnızca A-Z, a-z, 0-9, '-' ve '_').
     */
    public static String sanitizeBluetoothName(String rawName) {
        if (rawName == null) {
            return "";
        }
        String trimmed = rawName.trim();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < trimmed.length() && out.length() < MAX_RENAME_LENGTH; i++) {
            char ch = mapTurkishAscii(trimmed.charAt(i));
            if (ch == ' ') {
                if (out.length() > 0 && out.charAt(out.length() - 1) != '_') {
                    out.append('_');
                }
            } else if ((ch >= 'A' && ch <= 'Z')
                || (ch >= 'a' && ch <= 'z')
                || (ch >= '0' && ch <= '9')
                || ch == '-'
                || ch == '_') {
                out.append(ch);
            }
        }
        while (out.length() > 0 && out.charAt(out.length() - 1) == '_') {
            out.deleteCharAt(out.length() - 1);
        }
        return out.toString();
    }

    private static char mapTurkishAscii(char ch) {
        switch (ch) {
            case 'ç': return 'c';
            case 'Ç': return 'C';
            case 'ğ': return 'g';
            case 'Ğ': return 'G';
            case 'ı': return 'i';
            case 'İ': return 'I';
            case 'ö': return 'o';
            case 'Ö': return 'O';
            case 'ş': return 's';
            case 'Ş': return 'S';
            case 'ü': return 'u';
            case 'Ü': return 'U';
            default: return ch;
        }
    }

    /**
     * Arduino'nun Bluetooth modül adını AT komutuyla değiştirmesi için paket üretir:
     * [0xAC, uzunluk, asciiBaytlari..., (uzunluk ^ baytlar ^ 0x4D) & 0x7F]
     */
    public static byte[] encodeRenamePacket(String rawName) {
        String cleanName = sanitizeBluetoothName(rawName);
        if (cleanName.isEmpty()) {
            throw new IllegalArgumentException("Bluetooth adı boş olamaz.");
        }
        byte[] nameBytes = cleanName.getBytes(StandardCharsets.US_ASCII);
        byte[] packet = new byte[3 + nameBytes.length];
        packet[0] = RENAME_HEADER;
        packet[1] = (byte) nameBytes.length;

        int checksum = nameBytes.length ^ (RENAME_KEY & 0xFF);
        for (int i = 0; i < nameBytes.length; i++) {
            packet[2 + i] = nameBytes[i];
            checksum ^= (nameBytes[i] & 0xFF);
        }
        packet[2 + nameBytes.length] = (byte) (checksum & 0x7F);
        return packet;
    }

    public static byte[] encodePacket(int rawMask) {
        int cleanMask = sanitizeMask(rawMask);
        return new byte[] {
            PACKET_HEADER,
            (byte) cleanMask,
            (byte) (cleanMask ^ PACKET_KEY)
        };
    }

    public static byte[] encodeAnalogPacket(int throttle, int steering) {
        int t = clampAnalogAxis(throttle) + ANALOG_MAX_VALUE;
        int s = clampAnalogAxis(steering) + ANALOG_MAX_VALUE;
        int checksum = (t ^ s ^ ANALOG_KEY) & 0x7F;
        return new byte[] {
            ANALOG_HEADER,
            (byte) t,
            (byte) s,
            (byte) checksum
        };
    }

    public static byte[] encodeDabbleGamePadPacket(int rawMask) {
        int cleanMask = sanitizeMask(rawMask);
        int value0 = 0;
        int value = 0;

        if ((cleanMask & BIT_LEFT) != 0) {
            value0 |= (1 << DABBLE_SQUARE_BIT);
        }
        if ((cleanMask & BIT_RIGHT) != 0) {
            value0 |= (1 << DABBLE_CIRCLE_BIT);
        }
        if ((cleanMask & BIT_UP) != 0) {
            value |= (1 << DABBLE_UP_BIT);
        }
        if ((cleanMask & BIT_DOWN) != 0) {
            value |= (1 << DABBLE_DOWN_BIT);
        }

        return new byte[] {
            DABBLE_START_OF_FRAME,
            DABBLE_GAMEPAD_ID,
            DABBLE_GAMEPAD_DIGITAL,
            0x01,
            0x02,
            (byte) value0,
            (byte) value,
            DABBLE_END_OF_FRAME
        };
    }

    public static byte[] encodeDualPacket(int rawMask) {
        byte[] fast = encodePacket(rawMask);
        byte[] dabble = encodeDabbleGamePadPacket(rawMask);
        byte[] combined = new byte[fast.length + dabble.length];
        System.arraycopy(fast, 0, combined, 0, fast.length);
        System.arraycopy(dabble, 0, combined, fast.length, dabble.length);
        return combined;
    }

    public static byte[] encodeAnalogDualPacket(int throttle, int steering) {
        int t = clampAnalogAxis(throttle);
        int s = clampAnalogAxis(steering);
        int fallbackMask = toMask(t > 0, t < 0, s < 0, s > 0);
        byte[] analog = encodeAnalogPacket(t, s);
        byte[] dabble = encodeDabbleGamePadPacket(fallbackMask);
        byte[] combined = new byte[analog.length + dabble.length];
        System.arraycopy(analog, 0, combined, 0, analog.length);
        System.arraycopy(dabble, 0, combined, analog.length, dabble.length);
        return combined;
    }

    public static String describeActionTurkish(int rawMask) {
        int mask = sanitizeMask(rawMask);
        boolean up = (mask & BIT_UP) != 0;
        boolean down = (mask & BIT_DOWN) != 0;
        boolean left = (mask & BIT_LEFT) != 0;
        boolean right = (mask & BIT_RIGHT) != 0;

        if (up) {
            if (left) return "İLERİ + SOL";
            if (right) return "İLERİ + SAĞ";
            return "İLERİ";
        }
        if (down) {
            if (left) return "GERİ + SOL";
            if (right) return "GERİ + SAĞ";
            return "GERİ";
        }
        if (left) return "SOLA DÖN";
        if (right) return "SAĞA DÖN";
        return "DUR";
    }

    public static String describeAnalogTurkish(int throttle, int steering) {
        int t = clampAnalogAxis(throttle);
        int s = clampAnalogAxis(steering);
        if (t == 0 && s == 0) {
            return "DUR";
        }

        int tPercent = Math.round((Math.abs(t) * 100f) / ANALOG_MAX_VALUE);
        int sPercent = Math.round((Math.abs(s) * 100f) / ANALOG_MAX_VALUE);

        if (t == 0) {
            return s < 0 ? ("%" + sPercent + " SOL") : ("%" + sPercent + " SAĞ");
        }
        String gazMetin = "%" + tPercent + (t > 0 ? " İLERİ" : " GERİ");
        if (s == 0) {
            return gazMetin;
        }
        String yonMetin = s < 0 ? "SOL" : "SAĞ";
        return gazMetin + " + " + yonMetin;
    }
}
