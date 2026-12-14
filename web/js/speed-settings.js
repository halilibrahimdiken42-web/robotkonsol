import {
    ANALOG_MAX_VALUE,
    BIT_DOWN,
    BIT_LEFT,
    BIT_RIGHT,
    BIT_UP,
    clampAnalogAxis,
    sanitizeMask
} from './protocol.js';

export const MIN_SPEED_PERCENT = 15;
export const MAX_SPEED_PERCENT = 100;
export const SPEED_STEP = 5;

export const DEFAULT_SPEED_SETTINGS = Object.freeze({
    forward: 100,
    reverse: 100,
    turn: 100
});

export const SPEED_TUNING_PRESETS = Object.freeze([
    Object.freeze({ id: 'precision', label: 'Hassas', forward: 65, reverse: 55, turn: 40 }),
    Object.freeze({ id: 'balanced', label: 'Dengeli', forward: 85, reverse: 75, turn: 65 }),
    Object.freeze({ id: 'full', label: 'Tam Güç', forward: 100, reverse: 100, turn: 100 })
]);

/**
 * Yüzde değerini [MIN_SPEED_PERCENT, MAX_SPEED_PERCENT] aralığına sınırlar.
 */
export function clampSpeedPercent(value) {
    const num = Math.round(Number(value));
    if (!Number.isFinite(num)) return MAX_SPEED_PERCENT;
    if (num < MIN_SPEED_PERCENT) return MIN_SPEED_PERCENT;
    if (num > MAX_SPEED_PERCENT) return MAX_SPEED_PERCENT;
    return num;
}

/**
 * Kullanıcı veya localStorage nesnesini geçerli ileri/geri/dönüş yüzdelerine normalize eder.
 */
export function normalizeSpeedSettings(raw) {
    const src = raw && typeof raw === 'object' ? raw : {};
    return {
        forward: clampSpeedPercent(src.forward ?? MAX_SPEED_PERCENT),
        reverse: clampSpeedPercent(src.reverse ?? MAX_SPEED_PERCENT),
        turn: clampSpeedPercent(src.turn ?? MAX_SPEED_PERCENT)
    };
}

export function isFullPowerSettings(settings) {
    const norm = normalizeSpeedSettings(settings);
    return norm.forward === MAX_SPEED_PERCENT
        && norm.reverse === MAX_SPEED_PERCENT
        && norm.turn === MAX_SPEED_PERCENT;
}

export function matchingSpeedPreset(settings) {
    const norm = normalizeSpeedSettings(settings);
    return SPEED_TUNING_PRESETS.find((preset) => (
        preset.forward === norm.forward
        && preset.reverse === norm.reverse
        && preset.turn === norm.turn
    )) || null;
}

export function scaleAxisByPercent(rawAxis, percent) {
    const clean = clampAnalogAxis(rawAxis);
    if (clean === 0) return 0;
    const cleanPercent = clampSpeedPercent(percent);
    if (cleanPercent >= MAX_SPEED_PERCENT) return clean;
    const magnitude = Math.max(
        1,
        Math.min(ANALOG_MAX_VALUE, Math.round((Math.abs(clean) * cleanPercent) / 100))
    );
    return clean > 0 ? magnitude : -magnitude;
}

export function applySpeedToAnalog(rawThrottle, rawSteering, settings) {
    const norm = normalizeSpeedSettings(settings);
    const cleanT = clampAnalogAxis(rawThrottle);
    const cleanS = clampAnalogAxis(rawSteering);
    const throttlePercent = cleanT >= 0 ? norm.forward : norm.reverse;
    return {
        throttle: scaleAxisByPercent(cleanT, throttlePercent),
        steering: scaleAxisByPercent(cleanS, norm.turn)
    };
}

export function applySpeedToMask(rawMask, settings) {
    const cleanMask = sanitizeMask(rawMask);
    let rawThrottle = 0;
    if ((cleanMask & BIT_UP) !== 0) {
        rawThrottle = ANALOG_MAX_VALUE;
    } else if ((cleanMask & BIT_DOWN) !== 0) {
        rawThrottle = -ANALOG_MAX_VALUE;
    }

    let rawSteering = 0;
    if ((cleanMask & BIT_RIGHT) !== 0) {
        rawSteering = ANALOG_MAX_VALUE;
    } else if ((cleanMask & BIT_LEFT) !== 0) {
        rawSteering = -ANALOG_MAX_VALUE;
    }
    return applySpeedToAnalog(rawThrottle, rawSteering, settings);
}

export function formatSpeedPillLabel(settings) {
    const norm = normalizeSpeedSettings(settings);
    if (isFullPowerSettings(norm)) {
        return 'Hız';
    }
    if (norm.forward === norm.reverse) {
        return `${norm.forward}/${norm.turn}`;
    }
    return `${norm.forward}/${norm.reverse}/${norm.turn}`;
}
