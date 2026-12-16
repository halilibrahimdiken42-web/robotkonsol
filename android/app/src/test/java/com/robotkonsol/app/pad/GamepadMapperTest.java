package com.robotkonsol.app.pad;

import com.robotkonsol.app.protocol.RobotCommand;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GamepadMapperTest {

    @Test
    public void deadzoneAndExpo_filterSmallDriftAndShapeCurve() {
        assertEquals(0f, GamepadMapper.applyDeadzoneAndExpo(0f, GamepadMapper.STICK_DEADZONE, GamepadMapper.STICK_EXPO), 0.0001f);
        assertEquals(0f, GamepadMapper.applyDeadzoneAndExpo(0.12f, GamepadMapper.STICK_DEADZONE, GamepadMapper.STICK_EXPO), 0.0001f);
        assertEquals(0f, GamepadMapper.applyDeadzoneAndExpo(-0.13f, GamepadMapper.STICK_DEADZONE, GamepadMapper.STICK_EXPO), 0.0001f);

        float low = GamepadMapper.applyDeadzoneAndExpo(0.35f, GamepadMapper.STICK_DEADZONE, GamepadMapper.STICK_EXPO);
        float mid = GamepadMapper.applyDeadzoneAndExpo(0.65f, GamepadMapper.STICK_DEADZONE, GamepadMapper.STICK_EXPO);
        assertTrue(low > 0f && low < 0.25f);
        assertTrue(mid > low && mid < 0.65f);

        assertEquals(1f, GamepadMapper.applyDeadzoneAndExpo(1.5f, GamepadMapper.STICK_DEADZONE, GamepadMapper.STICK_EXPO), 0.0001f);
        assertEquals(-1f, GamepadMapper.applyDeadzoneAndExpo(-1.5f, GamepadMapper.STICK_DEADZONE, GamepadMapper.STICK_EXPO), 0.0001f);
    }

    @Test
    public void racingProfile_supportsTriggersBothSticksAndDpadPriority() {
        GamepadMapper.RawInput raw = new GamepadMapper.RawInput();
        raw.r2 = 1.0f;
        GamepadMapper.MappedOutput fwd = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 2);
        assertTrue(fwd.active);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, fwd.throttle);
        assertEquals(0, fwd.steering);

        raw = new GamepadMapper.RawInput();
        raw.l2 = 1.0f;
        GamepadMapper.MappedOutput rev = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 2);
        assertEquals(-RobotCommand.ANALOG_MAX_VALUE, rev.throttle);

        // Yarış modunda yalnızca sol çubuk X (leftX) yön verir; leftY ve rightX karışmaz
        raw = new GamepadMapper.RawInput();
        raw.r2 = 1.0f;
        raw.leftX = -1.0f;
        raw.leftY = 1.0f;
        raw.rightX = 1.0f;
        GamepadMapper.MappedOutput leftSteer = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 2);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, leftSteer.throttle);
        assertEquals(-RobotCommand.ANALOG_MAX_VALUE, leftSteer.steering);

        // Sol çubuk yukarı/aşağı eğilse bile R2/L2 basılı değilken gaz üretmemeli
        raw = new GamepadMapper.RawInput();
        raw.leftY = -1.0f;
        raw.rightX = 1.0f;
        raw.leftX = 1.0f;
        GamepadMapper.MappedOutput leftOnly = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 2);
        assertEquals(0, leftOnly.throttle);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, leftOnly.steering);

        // Sadece sağ çubuk oynatıldığında yarış modunda dönüş yapmamalı
        raw = new GamepadMapper.RawInput();
        raw.r2 = 1.0f;
        raw.rightX = 1.0f;
        GamepadMapper.MappedOutput ignoredRightX = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 2);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, ignoredRightX.throttle);
        assertEquals(0, ignoredRightX.steering);

        // D-Pad analoglara ve tetiklere önceliklidir
        raw.dpadUp = true;
        raw.dpadLeft = true;
        raw.r2 = 0f;
        raw.l2 = 1.0f;
        GamepadMapper.MappedOutput dpad = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 2);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, dpad.throttle);
        assertEquals(-RobotCommand.ANALOG_MAX_VALUE, dpad.steering);
    }

    @Test
    public void dualStickProfile_ignoresLeftXAndUsesRightX() {
        GamepadMapper.RawInput raw = new GamepadMapper.RawInput();
        raw.leftY = -1.0f; // Yukarı itiş -> +60 ileri
        raw.leftX = -1.0f; // Çift çubuk modunda görmezden gelinmeli
        raw.rightX = 0f;

        GamepadMapper.MappedOutput out = GamepadMapper.map(raw, GamepadMapper.Profile.DUAL_STICK, 2);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, out.throttle);
        assertEquals(0, out.steering);

        raw.rightX = 1.0f;
        out = GamepadMapper.map(raw, GamepadMapper.Profile.DUAL_STICK, 2);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, out.steering);
    }

    @Test
    public void speedPresetsBrakeTurboAndPrecision_workAsExpected() {
        GamepadMapper.RawInput raw = new GamepadMapper.RawInput();
        raw.r2 = 1.0f;
        raw.leftX = 1.0f;

        // %55 Hassas preset (index 0)
        GamepadMapper.MappedOutput slow = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 0);
        assertEquals(33, slow.throttle);
        assertEquals(33, slow.steering);
        assertEquals(55, slow.effectiveSpeedPercent);

        // × (Cross) -> geçici %100 Turbo
        raw.cross = true;
        GamepadMapper.MappedOutput turbo = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 0);
        assertTrue(turbo.turboActive);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, turbo.throttle);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, turbo.steering);
        assertEquals(100, turbo.effectiveSpeedPercent);

        // □ (Square) -> %100 modunda %50 Hassas
        raw.cross = false;
        raw.square = true;
        GamepadMapper.MappedOutput precision = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 2);
        assertTrue(precision.precisionActive);
        assertFalse(precision.turboActive);
        assertEquals(30, precision.throttle);
        assertEquals(30, precision.steering);
        assertEquals(50, precision.effectiveSpeedPercent);

        // ○ (Circle) -> Acil Fren her şeyi sıfırlar
        raw.circle = true;
        raw.cross = true;
        GamepadMapper.MappedOutput brake = GamepadMapper.map(raw, GamepadMapper.Profile.RACING, 2);
        assertTrue(brake.braking);
        assertTrue(brake.active);
        assertEquals(0, brake.throttle);
        assertEquals(0, brake.steering);
    }
}
