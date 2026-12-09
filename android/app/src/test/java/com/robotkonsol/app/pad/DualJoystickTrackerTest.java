package com.robotkonsol.app.pad;

import com.robotkonsol.app.protocol.RobotCommand;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DualJoystickTrackerTest {

    @Test
    public void multiTouchSticks_driveIndependentlyAndResetOnRelease() {
        DualJoystickTracker tracker = new DualJoystickTracker();
        // Sol merkez (200, 200), Sağ merkez (600, 200), maxTravel=100, splitX=400
        tracker.setGeometry(200f, 200f, 600f, 200f, 100f, 400f);

        // Sol başparmak tam yukarı itilir (y = 100 -> +1.0 -> +60)
        assertTrue(tracker.onPointerDown(0, 200f, 100f));
        assertTrue(tracker.isLeftActive());
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, tracker.getThrottle());
        assertEquals(0, tracker.getSteering());

        // Sağ başparmak yarı sağa itilir (x = 657 -> +0.57 -> deadzone 0.14 sonrası 0.5 * 60 = 30)
        assertTrue(tracker.onPointerDown(1, 657f, 200f));
        assertTrue(tracker.isRightActive());
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, tracker.getThrottle());
        assertEquals(30, tracker.getSteering());

        // Sol parmak tam geri kayar (y = 350 -> clamped -1.0 -> -60)
        tracker.onPointerMove(0, 200f, 350f);
        assertEquals(-RobotCommand.ANALOG_MAX_VALUE, tracker.getThrottle());
        assertEquals(30, tracker.getSteering());

        // Sol parmak kalkar -> gaz 0 olur, direksiyon korunur
        tracker.onPointerUp(0);
        assertFalse(tracker.isLeftActive());
        assertEquals(0, tracker.getThrottle());
        assertEquals(30, tracker.getSteering());

        // Sağ parmak kalkar -> tam dur
        tracker.onPointerUp(1);
        assertFalse(tracker.isRightActive());
        assertEquals(0, tracker.getSteering());
    }

    @Test
    public void deadzone_ignoresSmallAccidentalCenterTouches() {
        DualJoystickTracker tracker = new DualJoystickTracker();
        tracker.setGeometry(200f, 200f, 600f, 200f, 100f, 400f);

        // %10 sapma (< %14 deadzone) -> görsel konum değişir ama motor komutu 0 kalır
        tracker.onPointerDown(0, 200f, 190f);
        assertEquals(0, tracker.getThrottle());
        assertEquals(0.10f, tracker.getLeftVisualNormalized(), 0.001f);

        // Deadzone eşiği aşılınca oransal hız üretir
        tracker.onPointerMove(0, 200f, 143f); // 0.57 yukarı -> (0.57-0.14)/0.86 = 0.5 -> 30
        assertEquals(30, tracker.getThrottle());
    }

    @Test
    public void secondFingerOnOccupiedHalf_doesNotStealActiveStick() {
        DualJoystickTracker tracker = new DualJoystickTracker();
        tracker.setGeometry(200f, 200f, 600f, 200f, 100f, 400f);

        assertTrue(tracker.onPointerDown(1, 200f, 100f));
        assertFalse(tracker.onPointerDown(2, 210f, 300f));
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, tracker.getThrottle());

        tracker.onPointerMove(2, 210f, 300f);
        assertEquals(RobotCommand.ANALOG_MAX_VALUE, tracker.getThrottle());
    }

    @Test
    public void clearAll_resetsBothSticksToZero() {
        DualJoystickTracker tracker = new DualJoystickTracker();
        tracker.setGeometry(200f, 200f, 600f, 200f, 100f, 400f);

        tracker.onPointerDown(0, 200f, 100f);
        tracker.onPointerDown(1, 700f, 200f);
        assertEquals(60, tracker.getThrottle());
        assertEquals(60, tracker.getSteering());

        tracker.clearAll();
        assertFalse(tracker.isLeftActive());
        assertFalse(tracker.isRightActive());
        assertEquals(0, tracker.getThrottle());
        assertEquals(0, tracker.getSteering());
        assertEquals(0f, tracker.getLeftVisualNormalized(), 0.001f);
        assertEquals(0f, tracker.getRightVisualNormalized(), 0.001f);
    }
}
