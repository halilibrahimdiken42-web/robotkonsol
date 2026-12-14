package com.robotkonsol.app.pad;

import com.robotkonsol.app.protocol.RobotCommand;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DriveSpeedSettingsTest {

    @Test
    public void clampAndProgressRoundTripWorkWithinBounds() {
        assertEquals(DriveSpeedSettings.MIN_PERCENT, DriveSpeedSettings.clampPercent(0));
        assertEquals(DriveSpeedSettings.MIN_PERCENT, DriveSpeedSettings.clampPercent(-20));
        assertEquals(DriveSpeedSettings.MAX_PERCENT, DriveSpeedSettings.clampPercent(150));
        assertEquals(65, DriveSpeedSettings.clampPercent(65));

        for (int p = 0; p <= DriveSpeedSettings.SEEKBAR_MAX; p++) {
            int percent = DriveSpeedSettings.progressToPercent(p);
            assertEquals(p, DriveSpeedSettings.percentToProgress(percent));
        }
        assertEquals(15, DriveSpeedSettings.progressToPercent(0));
        assertEquals(100, DriveSpeedSettings.progressToPercent(DriveSpeedSettings.SEEKBAR_MAX));
    }

    @Test
    public void presetsAndFullPowerDetectionMatchExpectedValues() {
        DriveSpeedSettings full = DriveSpeedSettings.fullPower();
        assertTrue(full.isFullPower());
        assertEquals(DriveSpeedSettings.Preset.FULL, full.matchingPreset());

        DriveSpeedSettings precision = DriveSpeedSettings.fromPreset(DriveSpeedSettings.Preset.PRECISION);
        assertFalse(precision.isFullPower());
        assertEquals(65, precision.forwardPercent);
        assertEquals(55, precision.reversePercent);
        assertEquals(40, precision.turnPercent);
        assertEquals(DriveSpeedSettings.Preset.PRECISION, precision.matchingPreset());

        DriveSpeedSettings custom = precision.withTurn(50);
        assertNull(custom.matchingPreset());
    }

    @Test
    public void applyToAnalogScalesForwardReverseAndTurnIndependently() {
        DriveSpeedSettings settings = new DriveSpeedSettings(80, 50, 40);

        DriveSpeedSettings.ScaledCommand fwdTurn = settings.applyToAnalog(60, -60);
        assertEquals(48, fwdTurn.throttle);
        assertEquals(-24, fwdTurn.steering);

        DriveSpeedSettings.ScaledCommand revTurn = settings.applyToAnalog(-60, 60);
        assertEquals(-30, revTurn.throttle);
        assertEquals(24, revTurn.steering);

        DriveSpeedSettings.ScaledCommand zero = settings.applyToAnalog(0, 0);
        assertEquals(0, zero.throttle);
        assertEquals(0, zero.steering);

        // Küçük analog sapmalar asla 0'a yuvarlanıp kaybolmamalı
        DriveSpeedSettings lowSettings = new DriveSpeedSettings(15, 15, 15);
        DriveSpeedSettings.ScaledCommand tiny = lowSettings.applyToAnalog(1, -1);
        assertEquals(1, tiny.throttle);
        assertEquals(-1, tiny.steering);
    }

    @Test
    public void applyToMaskConvertsDigitalButtonsToScaledAnalog() {
        DriveSpeedSettings settings = new DriveSpeedSettings(70, 50, 40);

        DriveSpeedSettings.ScaledCommand upLeft = settings.applyToMask(RobotCommand.BIT_UP | RobotCommand.BIT_LEFT);
        assertEquals(42, upLeft.throttle);
        assertEquals(-24, upLeft.steering);

        DriveSpeedSettings.ScaledCommand downRight = settings.applyToMask(RobotCommand.BIT_DOWN | RobotCommand.BIT_RIGHT);
        assertEquals(-30, downRight.throttle);
        assertEquals(24, downRight.steering);

        DriveSpeedSettings.ScaledCommand conflict = settings.applyToMask(RobotCommand.BIT_UP | RobotCommand.BIT_DOWN);
        assertEquals(0, conflict.throttle);
        assertEquals(0, conflict.steering);
    }

    @Test
    public void formatPillLabelFormatsCompactly() {
        assertEquals("Hız", DriveSpeedSettings.fullPower().formatPillLabel());
        assertEquals("80/50", new DriveSpeedSettings(80, 80, 50).formatPillLabel());
        assertEquals("85/75/65", new DriveSpeedSettings(85, 75, 65).formatPillLabel());
    }
}
