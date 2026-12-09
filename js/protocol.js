export const PACKET_HEADER = 0xAA;
export const PACKET_KEY = 0x5A;

export const ANALOG_HEADER = 0xAB;
export const ANALOG_KEY = 0x35;
export const ANALOG_MAX_VALUE = 60;

export const RENAME_HEADER = 0xAC;
export const RENAME_KEY = 0x4D;
export const MAX_RENAME_LENGTH = 12;

export const DABBLE_START_OF_FRAME = 0xFF;
export const DABBLE_GAMEPAD_ID = 0x01;
export const DABBLE_GAMEPAD_DIGITAL = 0x01;
export const DABBLE_END_OF_FRAME = 0x00;

const DABBLE_CIRCLE_BIT = 3; // Sağ
const DABBLE_SQUARE_BIT = 5; // Sol
const DABBLE_UP_BIT = 0;     // İleri
const DABBLE_DOWN_BIT = 1;   // Geri

export const BIT_UP = 0x01;
export const BIT_DOWN = 0x02;
export const BIT_LEFT = 0x04;
export const BIT_RIGHT = 0x08;

const TURKISH_CHAR_MAP = {
    'ç': 'c', 'Ç': 'C',
    'ğ': 'g', 'Ğ': 'G',
    'ı': 'i', 'İ': 'I',
    'ö': 'o', 'Ö': 'O',
    'ş': 's', 'Ş': 'S',
    'ü': 'u', 'Ü': 'U'
};

export function toMask(up, down, left, right) {
    let mask = 0;
    if (Boolean(up) !== Boolean(down)) {
        mask |= up ? BIT_UP : BIT_DOWN;
    }
    if (Boolean(left) !== Boolean(right)) {
        mask |= left ? BIT_LEFT : BIT_RIGHT;
    }
    return mask;
}

export function sanitizeMask(rawMask) {
    let mask = (rawMask | 0) & 0x0F;
    if ((mask & BIT_UP) !== 0 && (mask & BIT_DOWN) !== 0) {
        mask &= ~(BIT_UP | BIT_DOWN);
    }
    if ((mask & BIT_LEFT) !== 0 && (mask & BIT_RIGHT) !== 0) {
        mask &= ~(BIT_LEFT | BIT_RIGHT);
    }
    return mask;
}

export function clampAnalogAxis(value) {
    const rounded = Math.round(Number(value) || 0);
    if (rounded < -ANALOG_MAX_VALUE) return -ANALOG_MAX_VALUE;
    if (rounded > ANALOG_MAX_VALUE) return ANALOG_MAX_VALUE;
    return rounded;
}

export function sanitizeBluetoothName(rawName) {
    if (typeof rawName !== 'string') {
        return '';
    }
    const trimmed = rawName.trim();
    let out = '';
    for (let i = 0; i < trimmed.length && out.length < MAX_RENAME_LENGTH; i++) {
        const mapped = TURKISH_CHAR_MAP[trimmed[i]] ?? trimmed[i];
        if (mapped === ' ') {
            if (out.length > 0 && out[out.length - 1] !== '_') {
                out += '_';
            }
        } else if (
            (mapped >= 'A' && mapped <= 'Z')
            || (mapped >= 'a' && mapped <= 'z')
            || (mapped >= '0' && mapped <= '9')
            || mapped === '-'
            || mapped === '_'
        ) {
            out += mapped;
        }
    }
    while (out.endsWith('_')) {
        out = out.slice(0, -1);
    }
    return out;
}

export function encodeRenamePacket(rawName) {
    const cleanName = sanitizeBluetoothName(rawName);
    if (!cleanName) {
        throw new Error('Bluetooth adı boş olamaz.');
    }
    const packet = new Uint8Array(3 + cleanName.length);
    packet[0] = RENAME_HEADER;
    packet[1] = cleanName.length;

    let checksum = cleanName.length ^ RENAME_KEY;
    for (let i = 0; i < cleanName.length; i++) {
        const code = cleanName.charCodeAt(i);
        packet[2 + i] = code;
        checksum ^= code;
    }
    packet[2 + cleanName.length] = checksum & 0x7F;
    return packet;
}

export function encodePacket(rawMask) {
    const cleanMask = sanitizeMask(rawMask);
    return new Uint8Array([
        PACKET_HEADER,
        cleanMask,
        cleanMask ^ PACKET_KEY
    ]);
}

export function encodeAnalogPacket(throttle, steering) {
    const t = clampAnalogAxis(throttle) + ANALOG_MAX_VALUE;
    const s = clampAnalogAxis(steering) + ANALOG_MAX_VALUE;
    const checksum = (t ^ s ^ ANALOG_KEY) & 0x7F;
    return new Uint8Array([
        ANALOG_HEADER,
        t,
        s,
        checksum
    ]);
}

export function encodeDabbleGamePadPacket(rawMask) {
    const cleanMask = sanitizeMask(rawMask);
    let value0 = 0;
    let value = 0;

    if ((cleanMask & BIT_LEFT) !== 0) {
        value0 |= (1 << DABBLE_SQUARE_BIT);
    }
    if ((cleanMask & BIT_RIGHT) !== 0) {
        value0 |= (1 << DABBLE_CIRCLE_BIT);
    }
    if ((cleanMask & BIT_UP) !== 0) {
        value |= (1 << DABBLE_UP_BIT);
    }
    if ((cleanMask & BIT_DOWN) !== 0) {
        value |= (1 << DABBLE_DOWN_BIT);
    }

    return new Uint8Array([
        DABBLE_START_OF_FRAME,
        DABBLE_GAMEPAD_ID,
        DABBLE_GAMEPAD_DIGITAL,
        0x01,
        0x02,
        value0,
        value,
        DABBLE_END_OF_FRAME
    ]);
}

export function encodeDualPacket(rawMask) {
    const fast = encodePacket(rawMask);
    const dabble = encodeDabbleGamePadPacket(rawMask);
    const combined = new Uint8Array(fast.length + dabble.length);
    combined.set(fast, 0);
    combined.set(dabble, fast.length);
    return combined;
}

export function encodeAnalogDualPacket(throttle, steering) {
    const t = clampAnalogAxis(throttle);
    const s = clampAnalogAxis(steering);
    const fallbackMask = toMask(t > 0, t < 0, s < 0, s > 0);
    const analog = encodeAnalogPacket(t, s);
    const dabble = encodeDabbleGamePadPacket(fallbackMask);
    const combined = new Uint8Array(analog.length + dabble.length);
    combined.set(analog, 0);
    combined.set(dabble, analog.length);
    return combined;
}

export function describeActionTurkish(rawMask) {
    const mask = sanitizeMask(rawMask);
    const up = (mask & BIT_UP) !== 0;
    const down = (mask & BIT_DOWN) !== 0;
    const left = (mask & BIT_LEFT) !== 0;
    const right = (mask & BIT_RIGHT) !== 0;

    if (up) {
        if (left) return 'İLERİ + SOL';
        if (right) return 'İLERİ + SAĞ';
        return 'İLERİ';
    }
    if (down) {
        if (left) return 'GERİ + SOL';
        if (right) return 'GERİ + SAĞ';
        return 'GERİ';
    }
    if (left) return 'SOLA DÖN';
    if (right) return 'SAĞA DÖN';
    return 'DUR';
}

export function describeAnalogTurkish(throttle, steering) {
    const t = clampAnalogAxis(throttle);
    const s = clampAnalogAxis(steering);
    if (t === 0 && s === 0) {
        return 'DUR';
    }

    const tPercent = Math.round((Math.abs(t) * 100) / ANALOG_MAX_VALUE);
    const sPercent = Math.round((Math.abs(s) * 100) / ANALOG_MAX_VALUE);

    if (t === 0) {
        return s < 0 ? `%${sPercent} SOL` : `%${sPercent} SAĞ`;
    }
    const gazMetin = `%${tPercent}${t > 0 ? ' İLERİ' : ' GERİ'}`;
    if (s === 0) {
        return gazMetin;
    }
    return `${gazMetin} + ${s < 0 ? 'SOL' : 'SAĞ'}`;
}
