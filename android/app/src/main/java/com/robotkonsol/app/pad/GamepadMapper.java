package com.robotkonsol.app.pad;

import com.robotkonsol.app.protocol.RobotCommand;

/**
 * PlayStation kolları (PS5 DualSense, PS4 DualShock ve standart gamepad'ler)
 * için saf Java giriş eşleyici. Android bağımlılığı içermez; birim testlerle
 * doğrudan doğrulanabilir.
 */
public final class GamepadMapper {

    public enum Profile {
        RACING,
        DUAL_STICK
    }

    public static final float[] SPEED_PRESETS = { 0.55f, 0.80f, 1.00f };
    public static final String[] SPEED_LABELS = { "Hassas", "Normal", "Tam Güç" };

    public static final float STICK_DEADZONE = 0.18f;
    public static final float TRIGGER_DEADZONE = 0.06f;
    public static final float STICK_EXPO = 0.35f;
    public static final float TRIGGER_EXPO = 0.30f;
    public static final float PRECISION_SPEED_CAP = 0.50f;

    public static final class RawInput {
        public float leftX;
        public float leftY;
        public float rightX;
        public float rightY;
        public float l2;
        public float r2;

        public boolean dpadUp;
        public boolean dpadDown;
        public boolean dpadLeft;
        public boolean dpadRight;

        public boolean cross;
        public boolean circle;
        public boolean square;
        public boolean triangle;
        public boolean l1;
        public boolean r1;
        public boolean options;

        public RawInput() {
        }

        public RawInput(RawInput other) {
            if (other == null) {
                return;
            }
            this.leftX = other.leftX;
            this.leftY = other.leftY;
            this.rightX = other.rightX;
            this.rightY = other.rightY;
            this.l2 = other.l2;
            this.r2 = other.r2;
            this.dpadUp = other.dpadUp;
            this.dpadDown = other.dpadDown;
            this.dpadLeft = other.dpadLeft;
            this.dpadRight = other.dpadRight;
            this.cross = other.cross;
            this.circle = other.circle;
            this.square = other.square;
            this.triangle = other.triangle;
            this.l1 = other.l1;
            this.r1 = other.r1;
            this.options = other.options;
        }
    }

    public static final class MappedOutput {
        public final int throttle;
        public final int steering;
        public final float visualThrottle;
        public final float visualSteering;
        public final float l2;
        public final float r2;
        public final boolean active;
        public final boolean braking;
        public final boolean turboActive;
        public final boolean precisionActive;
        public final int effectiveSpeedPercent;

        public MappedOutput(
            int throttle,
            int steering,
            float visualThrottle,
            float visualSteering,
            float l2,
            float r2,
            boolean active,
            boolean braking,
            boolean turboActive,
            boolean precisionActive,
            int effectiveSpeedPercent
        ) {
            this.throttle = throttle;
            this.steering = steering;
            this.visualThrottle = visualThrottle;
            this.visualSteering = visualSteering;
            this.l2 = l2;
            this.r2 = r2;
            this.active = active;
            this.braking = braking;
            this.turboActive = turboActive;
            this.precisionActive = precisionActive;
            this.effectiveSpeedPercent = effectiveSpeedPercent;
        }
    }

    private GamepadMapper() {
    }

    public static int clampSpeedIndex(int index) {
        if (index < 0) return 0;
        if (index >= SPEED_PRESETS.length) return SPEED_PRESETS.length - 1;
        return index;
    }

    public static String getProfileShortLabel(Profile profile) {
        return profile == Profile.DUAL_STICK ? "Çift Çubuk" : "Yarış (R2/L2)";
    }

    public static float applyDeadzoneAndExpo(float raw, float deadzone, float expo) {
        float clamped = clampUnit(raw);
        float abs = Math.abs(clamped);
        if (abs < deadzone) {
            return 0f;
        }
        float norm = (abs - deadzone) / (1f - deadzone);
        float curved = (1f - expo) * norm + expo * norm * norm * norm;
        return clamped > 0f ? curved : -curved;
    }

    public static MappedOutput map(RawInput rawInput, Profile profile, int speedIndex) {
        RawInput in = rawInput != null ? rawInput : new RawInput();
        Profile activeProfile = profile != null ? profile : Profile.RACING;
        int cleanSpeedIdx = clampSpeedIndex(speedIndex);
        float presetScale = SPEED_PRESETS[cleanSpeedIdx];

        boolean braking = in.circle;
        boolean precisionActive = in.square && !braking;
        boolean turboActive = in.cross && !braking && !precisionActive;

        float effectiveScale;
        if (braking) {
            effectiveScale = 0f;
        } else if (precisionActive) {
            effectiveScale = Math.min(presetScale, PRECISION_SPEED_CAP);
        } else if (turboActive) {
            effectiveScale = 1.00f;
        } else {
            effectiveScale = presetScale;
        }

        float l2 = clamp01(in.l2);
        float r2 = clamp01(in.r2);
        float r2Curved = applyDeadzoneAndExpo(r2, TRIGGER_DEADZONE, TRIGGER_EXPO);
        float l2Curved = applyDeadzoneAndExpo(l2, TRIGGER_DEADZONE, TRIGGER_EXPO);
        float triggerNet = r2Curved - l2Curved;
        float rawTriggerNet = r2 - l2;

        float stickThrottle = applyDeadzoneAndExpo(-in.leftY, STICK_DEADZONE, STICK_EXPO);
        float rightSteer = applyDeadzoneAndExpo(in.rightX, STICK_DEADZONE, STICK_EXPO);
        float leftSteer = applyDeadzoneAndExpo(in.leftX, STICK_DEADZONE, STICK_EXPO);

        int dpadT = (in.dpadUp ? 1 : 0) - (in.dpadDown ? 1 : 0);
        int dpadS = (in.dpadRight ? 1 : 0) - (in.dpadLeft ? 1 : 0);
        boolean dpadPressed = in.dpadUp || in.dpadDown || in.dpadLeft || in.dpadRight;

        float throttleNorm;
        if (dpadT != 0) {
            throttleNorm = dpadT;
        } else {
            throttleNorm = Math.abs(triggerNet) >= Math.abs(stickThrottle)
                ? triggerNet
                : stickThrottle;
        }

        float steeringNorm;
        if (dpadS != 0) {
            steeringNorm = dpadS;
        } else if (activeProfile == Profile.DUAL_STICK) {
            steeringNorm = rightSteer;
        } else {
            steeringNorm = Math.abs(rightSteer) >= Math.abs(leftSteer)
                ? rightSteer
                : leftSteer;
        }

        if (braking) {
            throttleNorm = 0f;
            steeringNorm = 0f;
        }

        float scaledT = clampUnit(throttleNorm * effectiveScale);
        float scaledS = clampUnit(steeringNorm * effectiveScale);
        int throttle = quantizeAnalog(scaledT);
        int steering = quantizeAnalog(scaledS);
        int effectiveSpeedPercent = Math.round(effectiveScale * 100f);

        boolean active = braking
            || throttle != 0
            || steering != 0
            || Math.abs(rawTriggerNet) > TRIGGER_DEADZONE
            || dpadPressed;

        return new MappedOutput(
            throttle,
            steering,
            scaledT,
            scaledS,
            l2,
            r2,
            active,
            braking,
            turboActive,
            precisionActive,
            effectiveSpeedPercent
        );
    }

    private static int quantizeAnalog(float normalized) {
        float clamped = clampUnit(normalized);
        if (clamped == 0f) {
            return 0;
        }
        int magnitude = Math.max(
            1,
            Math.min(RobotCommand.ANALOG_MAX_VALUE, Math.round(Math.abs(clamped) * RobotCommand.ANALOG_MAX_VALUE))
        );
        return clamped > 0f ? magnitude : -magnitude;
    }

    private static float clampUnit(float value) {
        if (Float.isNaN(value)) return 0f;
        if (value < -1f) return -1f;
        if (value > 1f) return 1f;
        return value;
    }

    private static float clamp01(float value) {
        if (Float.isNaN(value)) return 0f;
        if (value < 0f) return 0f;
        if (value > 1f) return 1f;
        return value;
    }
}
