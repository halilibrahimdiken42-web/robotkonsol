import { ANALOG_MAX_VALUE } from './protocol.js';

export const GamepadProfile = Object.freeze({
    RACING: 'RACING',
    DUAL_STICK: 'DUAL_STICK'
});

export const SPEED_PRESETS = Object.freeze([0.55, 0.80, 1.00]);
export const SPEED_LABELS = Object.freeze(['Hassas', 'Normal', 'Tam Güç']);
export const PROFILE_LABELS = Object.freeze({
    [GamepadProfile.RACING]: 'Yarış (R2/L2)',
    [GamepadProfile.DUAL_STICK]: 'Çift Çubuk (RC)'
});

export const STICK_DEADZONE = 0.18;
export const TRIGGER_DEADZONE = 0.06;
export const STICK_EXPO = 0.35;
export const TRIGGER_EXPO = 0.30;
export const PRECISION_SPEED_CAP = 0.50;

function clampUnit(value) {
    const n = Number(value);
    if (!Number.isFinite(n)) return 0;
    if (n < -1) return -1;
    if (n > 1) return 1;
    return n;
}

function clamp01(value) {
    const n = Number(value);
    if (!Number.isFinite(n)) return 0;
    if (n < 0) return 0;
    if (n > 1) return 1;
    return n;
}

export function clampSpeedIndex(index) {
    const n = Math.round(Number(index));
    if (!Number.isFinite(n)) return SPEED_PRESETS.length - 1;
    if (n < 0) return 0;
    if (n >= SPEED_PRESETS.length) return SPEED_PRESETS.length - 1;
    return n;
}

export function applyDeadzoneAndExpo(raw, deadzone = STICK_DEADZONE, expo = STICK_EXPO) {
    const clamped = clampUnit(raw);
    const abs = Math.abs(clamped);
    if (abs < deadzone) {
        return 0;
    }
    const norm = (abs - deadzone) / (1 - deadzone);
    const curved = (1 - expo) * norm + expo * norm * norm * norm;
    return clamped > 0 ? curved : -curved;
}

function quantizeAnalog(normalized) {
    const clamped = clampUnit(normalized);
    if (clamped === 0) return 0;
    const magnitude = Math.max(
        1,
        Math.min(ANALOG_MAX_VALUE, Math.round(Math.abs(clamped) * ANALOG_MAX_VALUE))
    );
    return clamped > 0 ? magnitude : -magnitude;
}

function isButtonPressed(btn) {
    if (!btn) return false;
    return Boolean(btn.pressed) || (typeof btn.value === 'number' && btn.value > 0.5);
}

function readButtonValue(btn) {
    if (!btn) return 0;
    if (typeof btn.value === 'number' && Number.isFinite(btn.value)) {
        return clamp01(btn.value);
    }
    return btn.pressed ? 1 : 0;
}

/**
 * DualSense / DualShock / standart Gamepad API verisini güvenli biçimde okur.
 * Standart olmayan sürücülerde yalnızca daha önce < -0.5 gözlenen eksenler
 * iki kutuplu tetik ((v + 1) / 2) olarak eşlenir; boşta duran 0.0 ekseni asla
 * %50 gaz üretmez.
 */
export function extractRawGamepadInput(gamepad, bipolarState = {}) {
    const empty = {
        leftX: 0,
        leftY: 0,
        rightX: 0,
        rightY: 0,
        l2: 0,
        r2: 0,
        dpadUp: false,
        dpadDown: false,
        dpadLeft: false,
        dpadRight: false,
        cross: false,
        circle: false,
        square: false,
        triangle: false,
        l1: false,
        r1: false,
        options: false
    };
    if (!gamepad) return empty;

    const axes = Array.isArray(gamepad.axes) ? gamepad.axes : [];
    const buttons = Array.isArray(gamepad.buttons) ? gamepad.buttons : [];
    const isStandard = gamepad.mapping === 'standard';

    const leftX = clampUnit(axes[0] ?? 0);
    const leftY = clampUnit(axes[1] ?? 0);
    const rightX = clampUnit(axes[2] ?? 0);
    const rightY = clampUnit(
        isStandard ? (axes[3] ?? 0) : (axes.length >= 6 ? (axes[5] ?? 0) : (axes[3] ?? 0))
    );

    let l2 = readButtonValue(buttons[6]);
    let r2 = readButtonValue(buttons[7]);

    if (!isStandard && axes.length >= 6) {
        if (typeof axes[3] === 'number') {
            if (axes[3] < -0.5) bipolarState.axis3Bipolar = true;
            if (l2 === 0 && bipolarState.axis3Bipolar) {
                l2 = clamp01((axes[3] + 1) / 2);
            }
        }
        if (typeof axes[4] === 'number') {
            if (axes[4] < -0.5) bipolarState.axis4Bipolar = true;
            if (r2 === 0 && bipolarState.axis4Bipolar) {
                r2 = clamp01((axes[4] + 1) / 2);
            }
        }
    }

    return {
        leftX,
        leftY,
        rightX,
        rightY,
        l2,
        r2,
        dpadUp: isButtonPressed(buttons[12]),
        dpadDown: isButtonPressed(buttons[13]),
        dpadLeft: isButtonPressed(buttons[14]),
        dpadRight: isButtonPressed(buttons[15]),
        cross: isButtonPressed(buttons[0]),
        circle: isButtonPressed(buttons[1]),
        square: isButtonPressed(buttons[2]),
        triangle: isButtonPressed(buttons[3]),
        l1: isButtonPressed(buttons[4]),
        r1: isButtonPressed(buttons[5]),
        options: isButtonPressed(buttons[9])
    };
}

/**
 * Fiziksel PlayStation kolu girdilerini Arduino 0xAB analog protokolüne
 * (-60..+60) ve dokunmatik görselleştirme değerlerine (-1..+1) çevirir.
 */
export function mapGamepadState(rawInput, config = {}) {
    const profile = config.profile === GamepadProfile.DUAL_STICK
        ? GamepadProfile.DUAL_STICK
        : GamepadProfile.RACING;
    const speedIndex = clampSpeedIndex(config.speedIndex);
    const presetScale = SPEED_PRESETS[speedIndex];

    const braking = Boolean(rawInput.circle);
    const precisionActive = Boolean(rawInput.square) && !braking;
    const turboActive = Boolean(rawInput.cross) && !braking && !precisionActive;

    const effectiveScale = braking
        ? 0
        : precisionActive
            ? Math.min(presetScale, PRECISION_SPEED_CAP)
            : turboActive
                ? 1.00
                : presetScale;

    const l2 = clamp01(rawInput.l2);
    const r2 = clamp01(rawInput.r2);
    const r2Curved = applyDeadzoneAndExpo(r2, TRIGGER_DEADZONE, TRIGGER_EXPO);
    const l2Curved = applyDeadzoneAndExpo(l2, TRIGGER_DEADZONE, TRIGGER_EXPO);
    const triggerNet = r2Curved - l2Curved;
    const rawTriggerNet = r2 - l2;

    const stickThrottle = applyDeadzoneAndExpo(-(rawInput.leftY || 0), STICK_DEADZONE, STICK_EXPO);
    const rightSteer = applyDeadzoneAndExpo(rawInput.rightX || 0, STICK_DEADZONE, STICK_EXPO);
    const leftSteer = applyDeadzoneAndExpo(rawInput.leftX || 0, STICK_DEADZONE, STICK_EXPO);

    const dpadT = (rawInput.dpadUp ? 1 : 0) - (rawInput.dpadDown ? 1 : 0);
    const dpadS = (rawInput.dpadRight ? 1 : 0) - (rawInput.dpadLeft ? 1 : 0);
    const dpadPressed = Boolean(
        rawInput.dpadUp || rawInput.dpadDown || rawInput.dpadLeft || rawInput.dpadRight
    );

    let throttleNorm = 0;
    if (dpadT !== 0) {
        throttleNorm = dpadT;
    } else {
        throttleNorm = Math.abs(triggerNet) >= Math.abs(stickThrottle)
            ? triggerNet
            : stickThrottle;
    }

    let steeringNorm = 0;
    if (dpadS !== 0) {
        steeringNorm = dpadS;
    } else if (profile === GamepadProfile.DUAL_STICK) {
        steeringNorm = rightSteer;
    } else {
        steeringNorm = Math.abs(rightSteer) >= Math.abs(leftSteer)
            ? rightSteer
            : leftSteer;
    }

    if (braking) {
        throttleNorm = 0;
        steeringNorm = 0;
    }

    const scaledT = clampUnit(throttleNorm * effectiveScale);
    const scaledS = clampUnit(steeringNorm * effectiveScale);
    const throttle = quantizeAnalog(scaledT);
    const steering = quantizeAnalog(scaledS);
    const effectiveSpeedPercent = Math.round(effectiveScale * 100);

    const active = braking
        || throttle !== 0
        || steering !== 0
        || Math.abs(rawTriggerNet) > TRIGGER_DEADZONE
        || dpadPressed;

    return {
        throttle,
        steering,
        visualThrottle: scaledT,
        visualSteering: scaledS,
        l2,
        r2,
        active,
        braking,
        turboActive,
        precisionActive,
        effectiveSpeedPercent
    };
}

/**
 * L1 / R1 / Üçgen / Options tuşları için yükselen kenar (rising-edge) algılayıcısı.
 */
export function processEdgeButtons(rawInput, prevButtons = {}, config = {}) {
    let profile = config.profile === GamepadProfile.DUAL_STICK
        ? GamepadProfile.DUAL_STICK
        : GamepadProfile.RACING;
    let speedIndex = clampSpeedIndex(config.speedIndex);
    let configChanged = false;
    let actionLabel = null;
    let openHelp = false;

    const l1Edge = Boolean(rawInput.l1) && !prevButtons.l1;
    const r1Edge = Boolean(rawInput.r1) && !prevButtons.r1;
    const triangleEdge = Boolean(rawInput.triangle) && !prevButtons.triangle;
    const optionsEdge = Boolean(rawInput.options) && !prevButtons.options;

    if (l1Edge) {
        const nextIdx = clampSpeedIndex(speedIndex - 1);
        if (nextIdx !== speedIndex) {
            speedIndex = nextIdx;
            configChanged = true;
        }
        actionLabel = `Hız Limiti: %${Math.round(SPEED_PRESETS[speedIndex] * 100)} (${SPEED_LABELS[speedIndex]})`;
    } else if (r1Edge) {
        const nextIdx = clampSpeedIndex(speedIndex + 1);
        if (nextIdx !== speedIndex) {
            speedIndex = nextIdx;
            configChanged = true;
        }
        actionLabel = `Hız Limiti: %${Math.round(SPEED_PRESETS[speedIndex] * 100)} (${SPEED_LABELS[speedIndex]})`;
    }

    if (triangleEdge) {
        profile = profile === GamepadProfile.RACING
            ? GamepadProfile.DUAL_STICK
            : GamepadProfile.RACING;
        configChanged = true;
        actionLabel = `Sürüş Modu: ${PROFILE_LABELS[profile]}`;
    }

    if (optionsEdge) {
        openHelp = true;
    }

    return {
        configChanged,
        profile,
        speedIndex,
        actionLabel,
        openHelp,
        nextPrevButtons: {
            l1: Boolean(rawInput.l1),
            r1: Boolean(rawInput.r1),
            triangle: Boolean(rawInput.triangle),
            options: Boolean(rawInput.options)
        }
    };
}

export function formatGamepadName(rawId) {
    const id = typeof rawId === 'string' ? rawId : '';
    const lower = id.toLowerCase();
    if (lower.includes('dualsense') || lower.includes('0ce6') || lower.includes('0df2')) {
        return 'PS5 DualSense';
    }
    if (lower.includes('dualshock') || lower.includes('05c4') || lower.includes('09cc')) {
        return 'PS4 DualShock';
    }
    if (lower.includes('wireless controller')) {
        return 'PS Kol';
    }
    const clean = id.replace(/\s*\(.*?\)\s*/g, ' ').trim();
    if (!clean) return 'Oyun Kolu';
    return clean.length > 20 ? `${clean.slice(0, 18)}…` : clean;
}

export class PhysicalGamepadManager {
    constructor(options = {}) {
        this.profile = options.initialProfile === GamepadProfile.DUAL_STICK
            ? GamepadProfile.DUAL_STICK
            : GamepadProfile.RACING;
        this.speedIndex = clampSpeedIndex(options.initialSpeedIndex);

        this.onConnectionChange = options.onConnectionChange || null;
        this.onDriveChange = options.onDriveChange || null;
        this.onConfigAction = options.onConfigAction || null;
        this.onToggleHelp = options.onToggleHelp || null;

        this.connectedIndex = null;
        this.connectedName = '';
        this.bipolarState = {};
        this.prevButtons = {};
        this.wasDriving = false;
        this.wasBraking = false;
        this.lastDriveSignature = '';

        this._rafId = null;
        this._standbyTimer = null;

        this._onGamepadConnected = (e) => {
            this._syncConnectedGamepad(e && e.gamepad ? e.gamepad : null);
            this._startLoop();
        };
        this._onGamepadDisconnected = () => {
            this._pollOnce();
        };
        this._onWakeInteraction = () => {
            this._pollOnce();
        };
    }

    static isSupported() {
        return typeof navigator !== 'undefined' && typeof navigator.getGamepads === 'function';
    }

    start() {
        if (typeof window === 'undefined' || !PhysicalGamepadManager.isSupported()) {
            return;
        }
        window.addEventListener('gamepadconnected', this._onGamepadConnected);
        window.addEventListener('gamepaddisconnected', this._onGamepadDisconnected);
        window.addEventListener('pointerdown', this._onWakeInteraction, { passive: true });
        window.addEventListener('keydown', this._onWakeInteraction, { passive: true });

        this._pollOnce();
        if (this.connectedIndex !== null) {
            this._startLoop();
        } else {
            this._startStandbyCheck();
        }
    }

    destroy() {
        if (typeof window !== 'undefined') {
            window.removeEventListener('gamepadconnected', this._onGamepadConnected);
            window.removeEventListener('gamepaddisconnected', this._onGamepadDisconnected);
            window.removeEventListener('pointerdown', this._onWakeInteraction);
            window.removeEventListener('keydown', this._onWakeInteraction);
        }
        this._stopLoop();
        this._stopStandbyCheck();
    }

    getConfig() {
        return {
            profile: this.profile,
            speedIndex: this.speedIndex,
            profileLabel: PROFILE_LABELS[this.profile],
            speedPercent: Math.round(SPEED_PRESETS[this.speedIndex] * 100),
            speedLabel: SPEED_LABELS[this.speedIndex]
        };
    }

    getConnectedInfo() {
        return {
            connected: this.connectedIndex !== null,
            name: this.connectedName
        };
    }

    setProfile(nextProfile) {
        const clean = nextProfile === GamepadProfile.DUAL_STICK
            ? GamepadProfile.DUAL_STICK
            : GamepadProfile.RACING;
        if (clean === this.profile) return;
        this.profile = clean;
        this.playHapticPulse(40, 0.3, 0.1);
        if (this.onConfigAction) {
            this.onConfigAction(`Sürüş Modu: ${PROFILE_LABELS[this.profile]}`, this.getConfig());
        }
    }

    setSpeedIndex(nextIdx) {
        const clean = clampSpeedIndex(nextIdx);
        if (clean === this.speedIndex) return;
        this.speedIndex = clean;
        this.playHapticPulse(40, 0.3, 0.1);
        const cfg = this.getConfig();
        if (this.onConfigAction) {
            this.onConfigAction(`Hız Limiti: %${cfg.speedPercent} (${cfg.speedLabel})`, cfg);
        }
    }

    clearDriveState() {
        this.wasDriving = false;
        this.wasBraking = false;
        this.lastDriveSignature = '';
    }

    resetDriveState() {
        const hadDrive = this.wasDriving;
        this.clearDriveState();
        if (hadDrive && this.onDriveChange) {
            this.onDriveChange(mapGamepadState({}, this.getConfig()), true);
        }
    }

    playHapticPulse(durationMs = 45, weakMagnitude = 0.35, strongMagnitude = 0.15) {
        if (this.connectedIndex === null || !PhysicalGamepadManager.isSupported()) return;
        try {
            const pads = navigator.getGamepads();
            const gp = pads && pads[this.connectedIndex];
            const actuator = gp && (gp.vibrationActuator || (gp.hapticActuators && gp.hapticActuators[0]));
            if (actuator && typeof actuator.playEffect === 'function') {
                actuator.playEffect('dual-rumble', {
                    startDelay: 0,
                    duration: durationMs,
                    weakMagnitude,
                    strongMagnitude
                }).catch(() => {});
            }
        } catch {
        }
    }

    _startLoop() {
        this._stopStandbyCheck();
        if (this._rafId !== null || typeof requestAnimationFrame !== 'function') return;
        const tick = () => {
            this._rafId = null;
            this._pollOnce();
            if (this.connectedIndex !== null) {
                this._rafId = requestAnimationFrame(tick);
            } else {
                this._startStandbyCheck();
            }
        };
        this._rafId = requestAnimationFrame(tick);
    }

    _stopLoop() {
        if (this._rafId !== null && typeof cancelAnimationFrame === 'function') {
            cancelAnimationFrame(this._rafId);
        }
        this._rafId = null;
    }

    _startStandbyCheck() {
        if (this._standbyTimer !== null || typeof setInterval !== 'function') return;
        this._standbyTimer = setInterval(() => {
            this._pollOnce();
        }, 600);
    }

    _stopStandbyCheck() {
        if (this._standbyTimer !== null) {
            clearInterval(this._standbyTimer);
            this._standbyTimer = null;
        }
    }

    _findPrimaryGamepad(preferredGamepad = null) {
        if (!PhysicalGamepadManager.isSupported()) return null;
        let pads = [];
        try {
            pads = Array.from(navigator.getGamepads() || []);
        } catch {
            return preferredGamepad && preferredGamepad.connected ? preferredGamepad : null;
        }

        if (this.connectedIndex !== null && pads[this.connectedIndex] && pads[this.connectedIndex].connected) {
            return pads[this.connectedIndex];
        }
        if (preferredGamepad && preferredGamepad.connected) {
            return preferredGamepad;
        }
        return pads.find((p) => p && p.connected) || null;
    }

    _syncConnectedGamepad(preferredGamepad = null) {
        const gp = this._findPrimaryGamepad(preferredGamepad);
        const nextIndex = gp ? gp.index : null;
        const nextName = gp ? formatGamepadName(gp.id) : '';

        if (nextIndex !== this.connectedIndex || nextName !== this.connectedName) {
            const prevConnected = this.connectedIndex !== null;
            this.connectedIndex = nextIndex;
            this.connectedName = nextName;
            this.bipolarState = {};
            this.prevButtons = {};

            if (!gp && prevConnected) {
                this.resetDriveState();
            }
            if (this.onConnectionChange) {
                this.onConnectionChange(this.getConnectedInfo());
            }
            if (gp) {
                this._startLoop();
            }
        }
        return gp;
    }

    _pollOnce() {
        const gp = this._syncConnectedGamepad();
        if (!gp) {
            return;
        }

        const raw = extractRawGamepadInput(gp, this.bipolarState);
        const edge = processEdgeButtons(raw, this.prevButtons, this.getConfig());
        this.prevButtons = edge.nextPrevButtons;

        if (edge.configChanged) {
            this.profile = edge.profile;
            this.speedIndex = edge.speedIndex;
            this.playHapticPulse(45, 0.35, 0.15);
            if (this.onConfigAction) {
                this.onConfigAction(edge.actionLabel, this.getConfig());
            }
        } else if (edge.actionLabel && this.onConfigAction) {
            this.onConfigAction(edge.actionLabel, this.getConfig());
        }

        if (edge.openHelp && this.onToggleHelp) {
            this.onToggleHelp();
        }

        const mapped = mapGamepadState(raw, this.getConfig());
        if (mapped.braking && !this.wasBraking) {
            this.playHapticPulse(75, 0.25, 0.65);
        }
        this.wasBraking = mapped.braking;

        const signature = `${mapped.active ? 1 : 0}|${mapped.throttle}|${mapped.steering}|${mapped.braking ? 1 : 0}|${mapped.turboActive ? 1 : 0}|${mapped.precisionActive ? 1 : 0}|${Math.round(mapped.l2 * 20)}|${Math.round(mapped.r2 * 20)}|${Math.round(mapped.visualThrottle * 50)}|${Math.round(mapped.visualSteering * 50)}`;

        if (mapped.active || this.wasDriving) {
            if (signature !== this.lastDriveSignature || mapped.active !== this.wasDriving) {
                const prevDriving = this.wasDriving;
                this.wasDriving = mapped.active;
                this.lastDriveSignature = mapped.active ? signature : '';
                if (this.onDriveChange) {
                    this.onDriveChange(mapped, prevDriving);
                }
            }
        }
    }
}
