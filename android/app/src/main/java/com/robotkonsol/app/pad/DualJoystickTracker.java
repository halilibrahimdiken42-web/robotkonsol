package com.robotkonsol.app.pad;

import com.robotkonsol.app.protocol.RobotCommand;

/**
 * PlayStation tarzı çift analog çubuk (Sol çubuk: İleri/Geri gaz,
 * Sağ çubuk: Sol/Sağ direksiyon) için saf Java çoklu dokunma takipçisi.
 */
public class DualJoystickTracker {

    public static final int NO_POINTER = -1;
    public static final float DEADZONE_FRACTION = 0.14f;

    private float leftCenterX;
    private float leftCenterY;
    private float rightCenterX;
    private float rightCenterY;
    private float maxTravelPx = 100f;
    private float splitX = 200f;

    private int leftPointerId = NO_POINTER;
    private int rightPointerId = NO_POINTER;

    // Görsel konum için [-1.0 .. +1.0] (yukarı/sağ pozitif)
    private float leftVisualNorm = 0f;
    private float rightVisualNorm = 0f;

    // Arduino'ya giden ölü bölge uygulanmış [-60 .. +60] değerler
    private int throttle = 0;
    private int steering = 0;

    public void setGeometry(
        float leftCenterX,
        float leftCenterY,
        float rightCenterX,
        float rightCenterY,
        float maxTravelPx,
        float splitX
    ) {
        this.leftCenterX = leftCenterX;
        this.leftCenterY = leftCenterY;
        this.rightCenterX = rightCenterX;
        this.rightCenterY = rightCenterY;
        this.maxTravelPx = Math.max(1f, maxTravelPx);
        this.splitX = splitX;
    }

    public boolean onPointerDown(int pointerId, float x, float y) {
        if (x < splitX) {
            if (leftPointerId == NO_POINTER) {
                leftPointerId = pointerId;
                updateLeftFromY(y);
                return true;
            }
        } else {
            if (rightPointerId == NO_POINTER) {
                rightPointerId = pointerId;
                updateRightFromX(x);
                return true;
            }
        }
        return false;
    }

    public void onPointerMove(int pointerId, float x, float y) {
        if (pointerId == leftPointerId) {
            updateLeftFromY(y);
        } else if (pointerId == rightPointerId) {
            updateRightFromX(x);
        }
    }

    public void onPointerUp(int pointerId) {
        if (pointerId == leftPointerId) {
            leftPointerId = NO_POINTER;
            leftVisualNorm = 0f;
            throttle = 0;
        } else if (pointerId == rightPointerId) {
            rightPointerId = NO_POINTER;
            rightVisualNorm = 0f;
            steering = 0;
        }
    }

    public void clearAll() {
        leftPointerId = NO_POINTER;
        rightPointerId = NO_POINTER;
        leftVisualNorm = 0f;
        rightVisualNorm = 0f;
        throttle = 0;
        steering = 0;
    }

    public boolean isLeftActive() {
        return leftPointerId != NO_POINTER;
    }

    public boolean isRightActive() {
        return rightPointerId != NO_POINTER;
    }

    public float getLeftVisualNormalized() {
        return leftVisualNorm;
    }

    public float getRightVisualNormalized() {
        return rightVisualNorm;
    }

    public int getThrottle() {
        return throttle;
    }

    public int getSteering() {
        return steering;
    }

    private void updateLeftFromY(float y) {
        // Ekran Y koordinatı aşağı arttığı için yukarı itiş pozitiftir
        float raw = clampUnit((leftCenterY - y) / maxTravelPx);
        leftVisualNorm = raw;
        throttle = quantizeWithDeadzone(raw);
    }

    private void updateRightFromX(float x) {
        float raw = clampUnit((x - rightCenterX) / maxTravelPx);
        rightVisualNorm = raw;
        steering = quantizeWithDeadzone(raw);
    }

    public static int quantizeWithDeadzone(float normalized) {
        float clamped = clampUnit(normalized);
        float abs = Math.abs(clamped);
        if (abs < DEADZONE_FRACTION) {
            return 0;
        }
        float scaled = (abs - DEADZONE_FRACTION) / (1f - DEADZONE_FRACTION);
        int magnitude = Math.max(1, Math.round(scaled * RobotCommand.ANALOG_MAX_VALUE));
        return clamped > 0f ? magnitude : -magnitude;
    }

    private static float clampUnit(float value) {
        if (value < -1f) return -1f;
        if (value > 1f) return 1f;
        return value;
    }
}
