package com.robotkonsol.app.pad;

import com.robotkonsol.app.protocol.RobotCommand;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ControlPadTrackerTest {

    @Test
    public void multiTouchDrivingSequence_supportsCurvedTurnsAndPointTurns() {
        ControlPadTracker tracker = new ControlPadTracker();

        // Sol başparmak İleri tuşuna basar
        int mask = tracker.onPointerDown(0, PadButton.UP);
        assertEquals(RobotCommand.BIT_UP, mask);
        assertTrue(tracker.isPressed(PadButton.UP));

        // Sağ başparmak basılıyken Sağ tuşuna basar (Kavisli İleri+Sağ)
        mask = tracker.onPointerDown(1, PadButton.RIGHT);
        assertEquals(RobotCommand.BIT_UP | RobotCommand.BIT_RIGHT, mask);

        // Sağ başparmak kayarak Sol tuşuna geçer (Kavisli İleri+Sol)
        mask = tracker.onPointerMove(1, PadButton.LEFT);
        assertEquals(RobotCommand.BIT_UP | RobotCommand.BIT_LEFT, mask);
        assertFalse(tracker.isPressed(PadButton.RIGHT));
        assertTrue(tracker.isPressed(PadButton.LEFT));

        // Sol başparmak kalkar, sağ başparmak Sol'da kalır (Nokta dönüşü)
        mask = tracker.onPointerUp(0);
        assertEquals(RobotCommand.BIT_LEFT, mask);

        // Sağ başparmak da kalkar (Dur)
        mask = tracker.onPointerUp(1);
        assertEquals(0, mask);
        assertFalse(tracker.isPressed(PadButton.LEFT));
    }

    @Test
    public void multiplePointersOnSameButton_keepButtonActiveUntilLastLifts() {
        ControlPadTracker tracker = new ControlPadTracker();

        assertEquals(RobotCommand.BIT_UP, tracker.onPointerDown(10, PadButton.UP));
        assertEquals(RobotCommand.BIT_UP, tracker.onPointerDown(11, PadButton.UP));
        assertEquals(RobotCommand.BIT_UP, tracker.onPointerUp(10));
        assertTrue(tracker.isPressed(PadButton.UP));
        assertEquals(0, tracker.onPointerUp(11));
        assertFalse(tracker.isPressed(PadButton.UP));
    }

    @Test
    public void simultaneousOppositeButtons_cancelConflictingAxisOnly() {
        ControlPadTracker tracker = new ControlPadTracker();

        tracker.onPointerDown(1, PadButton.UP);
        tracker.onPointerDown(2, PadButton.DOWN);
        int mask = tracker.onPointerDown(3, PadButton.RIGHT);

        assertEquals(RobotCommand.BIT_RIGHT, mask);
    }

    @Test
    public void clearAll_resetsAllTouchesToStop() {
        ControlPadTracker tracker = new ControlPadTracker();

        tracker.onPointerDown(0, PadButton.DOWN);
        tracker.onPointerDown(1, PadButton.LEFT);
        assertEquals(RobotCommand.BIT_DOWN | RobotCommand.BIT_LEFT, tracker.getCommandMask());

        assertEquals(0, tracker.clearAll());
        assertEquals(0, tracker.getCommandMask());
        assertTrue(tracker.getPressedButtons().isEmpty());
    }
}
