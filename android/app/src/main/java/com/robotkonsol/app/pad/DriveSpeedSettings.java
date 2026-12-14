package com.robotkonsol.app.pad;

import com.robotkonsol.app.protocol.RobotCommand;

/**
 * Maç öncesinde veya maç sırasında ileri, geri ve sağ/sol dönüş (manevra)
 * hızlarını bağımsız olarak ayarlamak için saf Java yapılandırma modeli.
 */
public final class DriveSpeedSettings {

    public static final int MIN_PERCENT = 15;
    public static final int MAX_PERCENT = 100;
    public static final int STEP_PERCENT = 5;
    public static final int SEEKBAR_MAX = (MAX_PERCENT - MIN_PERCENT) / STEP_PERCENT;

    public enum Preset {
        PRECISION(65, 55, 40),
        BALANCED(85, 75, 65),
        FULL(100, 100, 100);

        public final int forwardPercent;
        public final int reversePercent;
        public final int turnPercent;

        Preset(int forwardPercent, int reversePercent, int turnPercent) {
            this.forwardPercent = forwardPercent;
            this.reversePercent = reversePercent;
            this.turnPercent = turnPercent;
        }
    }

    public static final class ScaledCommand {
        public final int throttle;
        public final int steering;

        public ScaledCommand(int throttle, int steering) {
            this.throttle = throttle;
            this.steering = steering;
        }
    }

    public final int forwardPercent;
    public final int reversePercent;
    public final int turnPercent;

    public DriveSpeedSettings(int forwardPercent, int reversePercent, int turnPercent) {
        this.forwardPercent = clampPercent(forwardPercent);
        this.reversePercent = clampPercent(reversePercent);
        this.turnPercent = clampPercent(turnPercent);
    }

    public static DriveSpeedSettings fullPower() {
        return fromPreset(Preset.FULL);
    }

    public static DriveSpeedSettings fromPreset(Preset preset) {
        Preset target = preset != null ? preset : Preset.FULL;
        return new DriveSpeedSettings(
                target.forwardPercent,
                target.reversePercent,
                target.turnPercent
        );
    }

    public static int clampPercent(int percent) {
        if (percent < MIN_PERCENT) {
            return MIN_PERCENT;
        }
        if (percent > MAX_PERCENT) {
            return MAX_PERCENT;
        }
        return percent;
    }

    public static int percentToProgress(int percent) {
        return (clampPercent(percent) - MIN_PERCENT) / STEP_PERCENT;
    }

    public static int progressToPercent(int progress) {
        return clampPercent(MIN_PERCENT + progress * STEP_PERCENT);
    }

    public DriveSpeedSettings withForward(int nextForward) {
        return new DriveSpeedSettings(nextForward, reversePercent, turnPercent);
    }

    public DriveSpeedSettings withReverse(int nextReverse) {
        return new DriveSpeedSettings(forwardPercent, nextReverse, turnPercent);
    }

    public DriveSpeedSettings withTurn(int nextTurn) {
        return new DriveSpeedSettings(forwardPercent, reversePercent, nextTurn);
    }

    public boolean isFullPower() {
        return forwardPercent == MAX_PERCENT
                && reversePercent == MAX_PERCENT
                && turnPercent == MAX_PERCENT;
    }

    public Preset matchingPreset() {
        for (Preset preset : Preset.values()) {
            if (forwardPercent == preset.forwardPercent
                    && reversePercent == preset.reversePercent
                    && turnPercent == preset.turnPercent) {
                return preset;
            }
        }
        return null;
    }

    public static int scaleAxis(int rawAxis, int percent) {
        int clean = RobotCommand.clampAnalogAxis(rawAxis);
        if (clean == 0) {
            return 0;
        }
        int cleanPercent = clampPercent(percent);
        if (cleanPercent >= MAX_PERCENT) {
            return clean;
        }
        int magnitude = Math.max(
                1,
                Math.min(
                        RobotCommand.ANALOG_MAX_VALUE,
                        Math.round((Math.abs(clean) * cleanPercent) / 100f)
                )
        );
        return clean > 0 ? magnitude : -magnitude;
    }

    public ScaledCommand applyToAnalog(int rawThrottle, int rawSteering) {
        int cleanT = RobotCommand.clampAnalogAxis(rawThrottle);
        int cleanS = RobotCommand.clampAnalogAxis(rawSteering);
        int throttlePercent = cleanT >= 0 ? forwardPercent : reversePercent;
        return new ScaledCommand(
                scaleAxis(cleanT, throttlePercent),
                scaleAxis(cleanS, turnPercent)
        );
    }

    public ScaledCommand applyToMask(int rawMask) {
        int cleanMask = RobotCommand.sanitizeMask(rawMask);
        int rawThrottle = 0;
        if ((cleanMask & RobotCommand.BIT_UP) != 0) {
            rawThrottle = RobotCommand.ANALOG_MAX_VALUE;
        } else if ((cleanMask & RobotCommand.BIT_DOWN) != 0) {
            rawThrottle = -RobotCommand.ANALOG_MAX_VALUE;
        }

        int rawSteering = 0;
        if ((cleanMask & RobotCommand.BIT_RIGHT) != 0) {
            rawSteering = RobotCommand.ANALOG_MAX_VALUE;
        } else if ((cleanMask & RobotCommand.BIT_LEFT) != 0) {
            rawSteering = -RobotCommand.ANALOG_MAX_VALUE;
        }
        return applyToAnalog(rawThrottle, rawSteering);
    }

    public String formatPillLabel() {
        if (isFullPower()) {
            return "Hız";
        }
        if (forwardPercent == reversePercent) {
            return forwardPercent + "/" + turnPercent;
        }
        return forwardPercent + "/" + reversePercent + "/" + turnPercent;
    }
}
