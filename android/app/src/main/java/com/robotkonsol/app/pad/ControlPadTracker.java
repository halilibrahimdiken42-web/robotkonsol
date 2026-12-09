package com.robotkonsol.app.pad;

import com.robotkonsol.app.protocol.RobotCommand;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

/**
 * Çoklu dokunma (multi-touch) parmak kimliklerini düğme durumlarına ve
 * robot komut maskesine dönüştüren saf Java durum yöneticisi.
 */
public class ControlPadTracker {

    private final Map<Integer, PadButton> activePointers = new HashMap<>();

    public int onPointerDown(int pointerId, PadButton hitButton) {
        if (hitButton != null) {
            activePointers.put(pointerId, hitButton);
        } else {
            activePointers.remove(pointerId);
        }
        return getCommandMask();
    }

    public int onPointerMove(int pointerId, PadButton hitButton) {
        if (hitButton != null) {
            activePointers.put(pointerId, hitButton);
        } else {
            activePointers.remove(pointerId);
        }
        return getCommandMask();
    }

    public int onPointerUp(int pointerId) {
        activePointers.remove(pointerId);
        return getCommandMask();
    }

    public int clearAll() {
        activePointers.clear();
        return 0;
    }

    public boolean isPressed(PadButton button) {
        return activePointers.containsValue(button);
    }

    public EnumSet<PadButton> getPressedButtons() {
        EnumSet<PadButton> set = EnumSet.noneOf(PadButton.class);
        set.addAll(activePointers.values());
        return set;
    }

    public int getCommandMask() {
        boolean up = false;
        boolean down = false;
        boolean left = false;
        boolean right = false;

        for (PadButton btn : activePointers.values()) {
            switch (btn) {
                case UP:
                    up = true;
                    break;
                case DOWN:
                    down = true;
                    break;
                case LEFT:
                    left = true;
                    break;
                case RIGHT:
                    right = true;
                    break;
            }
        }
        return RobotCommand.toMask(up, down, left, right);
    }
}
