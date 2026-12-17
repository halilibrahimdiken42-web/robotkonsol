import { ANALOG_MAX_VALUE, toMask } from './protocol.js';

export const PadButton = Object.freeze({
    UP: 'UP',
    DOWN: 'DOWN',
    LEFT: 'LEFT',
    RIGHT: 'RIGHT'
});

/**
 * 4 Dev Tuş Modu için çoklu dokunma (multi-touch) parmak takipçisi.
 */
export class ControlPadTracker {
    constructor() {
        this.activePointers = new Map();
    }

    onPointerDown(pointerId, hitButton) {
        if (hitButton) {
            this.activePointers.set(pointerId, hitButton);
        } else {
            this.activePointers.delete(pointerId);
        }
        return this.getCommandMask();
    }

    onPointerMove(pointerId, hitButton) {
        if (hitButton) {
            this.activePointers.set(pointerId, hitButton);
        } else {
            this.activePointers.delete(pointerId);
        }
        return this.getCommandMask();
    }

    onPointerUp(pointerId) {
        this.activePointers.delete(pointerId);
        return this.getCommandMask();
    }

    clearAll() {
        this.activePointers.clear();
        return 0;
    }

    isPressed(button) {
        for (const val of this.activePointers.values()) {
            if (val === button) return true;
        }
        return false;
    }

    getPressedButtons() {
        return new Set(this.activePointers.values());
    }

    getCommandMask() {
        let up = false;
        let down = false;
        let left = false;
        let right = false;

        for (const btn of this.activePointers.values()) {
            if (btn === PadButton.UP) up = true;
            else if (btn === PadButton.DOWN) down = true;
            else if (btn === PadButton.LEFT) left = true;
            else if (btn === PadButton.RIGHT) right = true;
        }
        return toMask(up, down, left, right);
    }
}

export const DEADZONE_FRACTION = 0.14;
export const NO_POINTER = -1;

/**
 * PlayStation çift analog joystick modu için çoklu dokunma takipçisi.
 */
export class DualJoystickTracker {
    constructor() {
        this.leftCenterX = 0;
        this.leftCenterY = 0;
        this.rightCenterX = 0;
        this.rightCenterY = 0;
        this.maxTravelPx = 100;
        this.splitX = 200;

        this.leftPointerId = NO_POINTER;
        this.rightPointerId = NO_POINTER;
        this.leftVisualNorm = 0;
        this.rightVisualNorm = 0;
        this.throttle = 0;
        this.steering = 0;
    }

    setGeometry(leftCenterX, leftCenterY, rightCenterX, rightCenterY, maxTravelPx, splitX) {
        this.leftCenterX = leftCenterX;
        this.leftCenterY = leftCenterY;
        this.rightCenterX = rightCenterX;
        this.rightCenterY = rightCenterY;
        this.maxTravelPx = Math.max(1, maxTravelPx);
        this.splitX = splitX;
    }

    onPointerDown(pointerId, x, y) {
        if (x < this.splitX) {
            if (this.leftPointerId === NO_POINTER) {
                this.leftPointerId = pointerId;
                this._updateLeftFromY(y);
                return true;
            }
        } else if (this.rightPointerId === NO_POINTER) {
            this.rightPointerId = pointerId;
            this._updateRightFromX(x);
            return true;
        }
        return false;
    }

    onPointerMove(pointerId, x, y) {
        if (pointerId === this.leftPointerId) {
            this._updateLeftFromY(y);
        } else if (pointerId === this.rightPointerId) {
            this._updateRightFromX(x);
        }
    }

    onPointerUp(pointerId) {
        if (pointerId === this.leftPointerId) {
            this.leftPointerId = NO_POINTER;
            this.leftVisualNorm = 0;
            this.throttle = 0;
        } else if (pointerId === this.rightPointerId) {
            this.rightPointerId = NO_POINTER;
            this.rightVisualNorm = 0;
            this.steering = 0;
        }
    }

    clearAll() {
        this.leftPointerId = NO_POINTER;
        this.rightPointerId = NO_POINTER;
        this.leftVisualNorm = 0;
        this.rightVisualNorm = 0;
        this.throttle = 0;
        this.steering = 0;
    }

    isLeftActive() {
        return this.leftPointerId !== NO_POINTER;
    }

    isRightActive() {
        return this.rightPointerId !== NO_POINTER;
    }

    _updateLeftFromY(y) {
        const raw = clampUnit((this.leftCenterY - y) / this.maxTravelPx);
        this.leftVisualNorm = raw;
        this.throttle = quantizeWithDeadzone(raw);
    }

    _updateRightFromX(x) {
        const raw = clampUnit((x - this.rightCenterX) / this.maxTravelPx);
        this.rightVisualNorm = raw;
        this.steering = quantizeWithDeadzone(raw);
    }
}

export function quantizeWithDeadzone(normalized) {
    const clamped = clampUnit(normalized);
    const abs = Math.abs(clamped);
    if (abs < DEADZONE_FRACTION) {
        return 0;
    }
    const scaled = (abs - DEADZONE_FRACTION) / (1 - DEADZONE_FRACTION);
    const magnitude = Math.max(1, Math.round(scaled * ANALOG_MAX_VALUE));
    return clamped > 0 ? magnitude : -magnitude;
}

function clampUnit(value) {
    if (value < -1) return -1;
    if (value > 1) return 1;
    return value;
}

export const HM10_SERVICE_UUID = '0000ffe0-0000-1000-8000-00805f9b34fb';
export const HM10_CHAR_UUID = '0000ffe1-0000-1000-8000-00805f9b34fb';
export const HM10_ALT_WRITE_CHAR_UUID = '0000ffe2-0000-1000-8000-00805f9b34fb';

export const NORDIC_SERVICE_UUID = '6e400001-b5a3-f393-e0a9-e50e24dcca9e';
export const NORDIC_RX_CHAR_UUID = '6e400002-b5a3-f393-e0a9-e50e24dcca9e';

export const FFF0_SERVICE_UUID = '0000fff0-0000-1000-8000-00805f9b34fb';
export const FFF2_CHAR_UUID = '0000fff2-0000-1000-8000-00805f9b34fb';
export const FFF1_CHAR_UUID = '0000fff1-0000-1000-8000-00805f9b34fb';

export const ISSC_SERVICE_UUID = '49535343-fe7d-4ae5-8fa9-9fafd205e455';
export const ISSC_WRITE_CHAR_UUID = '49535343-8841-43f4-a8d4-ecbe34729bb3';

export const OPTIONAL_BLE_SERVICES = [
    HM10_SERVICE_UUID,
    NORDIC_SERVICE_UUID,
    FFF0_SERVICE_UUID,
    ISSC_SERVICE_UUID
];

const IGNORED_STANDARD_SERVICES = new Set([
    '00001800-0000-1000-8000-00805f9b34fb',
    '00001801-0000-1000-8000-00805f9b34fb',
    '0000180a-0000-1000-8000-00805f9b34fb',
    '0000180f-0000-1000-8000-00805f9b34fb'
]);

export function normalizeBleUuid(uuid) {
    if (typeof uuid !== 'string') return '';
    let clean = uuid.trim().toLowerCase();
    if (clean.startsWith('0x')) {
        clean = clean.slice(2);
    }
    if (/^[0-9a-f]{4}$/.test(clean)) {
        return `0000${clean}-0000-1000-8000-00805f9b34fb`;
    }
    if (/^[0-9a-f]{8}$/.test(clean)) {
        return `${clean}-0000-1000-8000-00805f9b34fb`;
    }
    return clean;
}

export function isWritableProperties(props) {
    if (!props) return false;
    return Boolean(props.writeWithoutResponse || props.write);
}

/**
 * Web Bluetooth keşfedilen karakteristikler arasından HM-10 / BT05 / Nordic / FFF0
 * yazılabilir seri port karakteristiğini öncelik sırasıyla seçer.
 */
export function selectWritableCharacteristic(candidates) {
    if (!Array.isArray(candidates) || candidates.length === 0) {
        return null;
    }

    const normalized = candidates.map((c) => ({
        original: c,
        serviceUuid: normalizeBleUuid(c.serviceUuid),
        characteristicUuid: normalizeBleUuid(c.characteristicUuid),
        properties: c.properties || {}
    }));

    const findExact = (svc, chr) =>
        normalized.find(
            (c) => c.serviceUuid === svc && c.characteristicUuid === chr && isWritableProperties(c.properties)
        );

    const findAnyInService = (svc) =>
        normalized.find((c) => c.serviceUuid === svc && isWritableProperties(c.properties));

    const match =
        findExact(HM10_SERVICE_UUID, HM10_CHAR_UUID)
        || findExact(HM10_SERVICE_UUID, HM10_ALT_WRITE_CHAR_UUID)
        || findAnyInService(HM10_SERVICE_UUID)
        || findExact(NORDIC_SERVICE_UUID, NORDIC_RX_CHAR_UUID)
        || findExact(FFF0_SERVICE_UUID, FFF2_CHAR_UUID)
        || findExact(FFF0_SERVICE_UUID, FFF1_CHAR_UUID)
        || findExact(ISSC_SERVICE_UUID, ISSC_WRITE_CHAR_UUID)
        || normalized.find(
            (c) => !IGNORED_STANDARD_SERVICES.has(c.serviceUuid) && isWritableProperties(c.properties)
        );

    return match ? match.original : null;
}
