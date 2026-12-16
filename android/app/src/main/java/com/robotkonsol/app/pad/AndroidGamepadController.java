package com.robotkonsol.app.pad;

import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.Locale;

/**
 * Android Bluetooth / USB üzerinden bağlanan PlayStation DualSense, DualShock 4
 * ve standart oyun kollarını dinleyip {@link GamepadMapper} ile yorumlar.
 */
public class AndroidGamepadController implements InputManager.InputDeviceListener {

    public interface Callback {
        void onControllerConnectionChanged(boolean connected, String controllerName);

        void onDriveOutput(GamepadMapper.MappedOutput output, boolean wasDriving);

        void onConfigAction(String toastMessage, GamepadMapper.Profile profile, int speedIndex);

        void onToggleHelp();
    }

    private final InputManager inputManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Callback callback;

    private final GamepadMapper.RawInput raw = new GamepadMapper.RawInput();
    private boolean hatUp = false;
    private boolean hatDown = false;
    private boolean hatLeft = false;
    private boolean hatRight = false;
    private boolean keyDpadUp = false;
    private boolean keyDpadDown = false;
    private boolean keyDpadLeft = false;
    private boolean keyDpadRight = false;
    private float analogL2 = 0f;
    private float analogR2 = 0f;
    private boolean keyL2 = false;
    private boolean keyR2 = false;

    private GamepadMapper.Profile profile;
    private int speedIndex;

    private int activeDeviceId = -1;
    private String activeDeviceName = "";
    private boolean wasDriving = false;
    private String lastSignature = "";
    private boolean listening = false;

    public AndroidGamepadController(
        Context context,
        GamepadMapper.Profile initialProfile,
        int initialSpeedIndex,
        Callback callback
    ) {
        this.inputManager = (InputManager) context.getSystemService(Context.INPUT_SERVICE);
        this.profile = initialProfile != null ? initialProfile : GamepadMapper.Profile.RACING;
        this.speedIndex = GamepadMapper.clampSpeedIndex(initialSpeedIndex);
        this.callback = callback;
    }

    public void start() {
        if (!listening && inputManager != null) {
            inputManager.registerInputDeviceListener(this, handler);
            listening = true;
        }
        rescanConnectedDevices();
    }

    public void stop() {
        if (listening && inputManager != null) {
            inputManager.unregisterInputDeviceListener(this);
            listening = false;
        }
        resetInputs();
    }

    public GamepadMapper.Profile getProfile() {
        return profile;
    }

    public int getSpeedIndex() {
        return speedIndex;
    }

    public boolean isConnected() {
        return activeDeviceId != -1;
    }

    public String getConnectedName() {
        return activeDeviceName;
    }

    public void setProfile(GamepadMapper.Profile nextProfile) {
        GamepadMapper.Profile clean = nextProfile != null ? nextProfile : GamepadMapper.Profile.RACING;
        if (clean == this.profile) {
            return;
        }
        this.profile = clean;
        if (callback != null) {
            callback.onConfigAction(
                "Sürüş Modu: " + GamepadMapper.getProfileShortLabel(clean),
                this.profile,
                this.speedIndex
            );
        }
        dispatchMappedOutput();
    }

    public void setSpeedIndex(int nextSpeedIndex) {
        int clean = GamepadMapper.clampSpeedIndex(nextSpeedIndex);
        if (clean == this.speedIndex) {
            return;
        }
        this.speedIndex = clean;
        int pct = Math.round(GamepadMapper.SPEED_PRESETS[clean] * 100f);
        if (callback != null) {
            callback.onConfigAction(
                "Hız Limiti: %" + pct + " (" + GamepadMapper.SPEED_LABELS[clean] + ")",
                this.profile,
                this.speedIndex
            );
        }
        dispatchMappedOutput();
    }

    public void clearDriveStateOnly() {
        clearRawValues();
        wasDriving = false;
        lastSignature = "";
    }

    public void resetInputs() {
        boolean prevDriving = wasDriving;
        clearRawValues();
        wasDriving = false;
        lastSignature = "";
        if (prevDriving && callback != null) {
            callback.onDriveOutput(GamepadMapper.map(raw, profile, speedIndex), true);
        }
    }

    public void rescanConnectedDevices() {
        if (inputManager == null) {
            return;
        }
        int[] ids = inputManager.getInputDeviceIds();
        int foundId = -1;
        String foundName = "";

        if (activeDeviceId != -1) {
            InputDevice existing = InputDevice.getDevice(activeDeviceId);
            if (isGamepadDevice(existing)) {
                foundId = existing.getId();
                foundName = formatControllerName(existing);
            }
        }

        if (foundId == -1) {
            for (int id : ids) {
                InputDevice dev = InputDevice.getDevice(id);
                if (isGamepadDevice(dev)) {
                    foundId = dev.getId();
                    foundName = formatControllerName(dev);
                    break;
                }
            }
        }

        if (foundId != activeDeviceId || !foundName.equals(activeDeviceName)) {
            boolean prevConnected = activeDeviceId != -1;
            activeDeviceId = foundId;
            activeDeviceName = foundName;
            if (foundId == -1 && prevConnected) {
                resetInputs();
            }
            if (callback != null) {
                callback.onControllerConnectionChanged(foundId != -1, foundName);
            }
        }
    }

    @Override
    public void onInputDeviceAdded(int deviceId) {
        rescanConnectedDevices();
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        if (deviceId == activeDeviceId) {
            activeDeviceId = -1;
            activeDeviceName = "";
            resetInputs();
            if (callback != null) {
                callback.onControllerConnectionChanged(false, "");
            }
        } else {
            rescanConnectedDevices();
        }
    }

    @Override
    public void onInputDeviceChanged(int deviceId) {
        rescanConnectedDevices();
    }

    public boolean handleGenericMotionEvent(MotionEvent event) {
        if (event == null || !isFromGamepadSource(event.getSource())) {
            return false;
        }
        if (event.getAction() != MotionEvent.ACTION_MOVE) {
            return false;
        }

        ensureDeviceTracked(event.getDevice());
        InputDevice device = event.getDevice();

        raw.leftX = getCenteredAxis(event, device, MotionEvent.AXIS_X);
        raw.leftY = getCenteredAxis(event, device, MotionEvent.AXIS_Y);

        float rx = hasAxis(device, MotionEvent.AXIS_Z)
            ? getCenteredAxis(event, device, MotionEvent.AXIS_Z)
            : getCenteredAxis(event, device, MotionEvent.AXIS_RX);
        float ry = hasAxis(device, MotionEvent.AXIS_RZ)
            ? getCenteredAxis(event, device, MotionEvent.AXIS_RZ)
            : getCenteredAxis(event, device, MotionEvent.AXIS_RY);
        raw.rightX = rx;
        raw.rightY = ry;

        float l2Val = readTriggerAxis(event, device, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE);
        float r2Val = readTriggerAxis(event, device, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS);
        analogL2 = l2Val;
        analogR2 = r2Val;
        syncCombinedTriggers();

        float hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
        float hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
        hatLeft = hatX < -0.5f;
        hatRight = hatX > 0.5f;
        hatUp = hatY < -0.5f;
        hatDown = hatY > 0.5f;
        syncCombinedDpad();

        dispatchMappedOutput();
        return true;
    }

    public boolean handleKeyEvent(KeyEvent event) {
        if (event == null) {
            return false;
        }
        int keyCode = event.getKeyCode();
        if (!isHandledGamepadKey(keyCode, event)) {
            return false;
        }

        ensureDeviceTracked(event.getDevice());

        int action = event.getAction();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) {
            return true;
        }
        boolean isDown = action == KeyEvent.ACTION_DOWN;
        boolean isInitialPress = isDown && event.getRepeatCount() == 0;

        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A:
                raw.cross = isDown;
                break;
            case KeyEvent.KEYCODE_BUTTON_B:
                raw.circle = isDown;
                break;
            case KeyEvent.KEYCODE_BUTTON_X:
                raw.square = isDown;
                break;
            case KeyEvent.KEYCODE_BUTTON_Y:
                raw.triangle = isDown;
                if (isInitialPress) {
                    GamepadMapper.Profile next = (profile == GamepadMapper.Profile.RACING)
                        ? GamepadMapper.Profile.DUAL_STICK
                        : GamepadMapper.Profile.RACING;
                    setProfile(next);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
                raw.l1 = isDown;
                if (isInitialPress) {
                    adjustSpeedBy(-1);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_R1:
                raw.r1 = isDown;
                if (isInitialPress) {
                    adjustSpeedBy(1);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_L2:
                keyL2 = isDown;
                syncCombinedTriggers();
                break;
            case KeyEvent.KEYCODE_BUTTON_R2:
                keyR2 = isDown;
                syncCombinedTriggers();
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                keyDpadUp = isDown;
                syncCombinedDpad();
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                keyDpadDown = isDown;
                syncCombinedDpad();
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                keyDpadLeft = isDown;
                syncCombinedDpad();
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                keyDpadRight = isDown;
                syncCombinedDpad();
                break;
            case KeyEvent.KEYCODE_BUTTON_START:
                raw.options = isDown;
                if (isInitialPress && callback != null) {
                    callback.onToggleHelp();
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_BUTTON_THUMBL:
            case KeyEvent.KEYCODE_BUTTON_THUMBR:
                return true;
            default:
                return false;
        }

        dispatchMappedOutput();
        return true;
    }

    private void adjustSpeedBy(int delta) {
        int nextIdx = GamepadMapper.clampSpeedIndex(speedIndex + delta);
        if (nextIdx != speedIndex) {
            setSpeedIndex(nextIdx);
        } else if (callback != null) {
            int pct = Math.round(GamepadMapper.SPEED_PRESETS[speedIndex] * 100f);
            callback.onConfigAction(
                "Hız Limiti: %" + pct + " (" + GamepadMapper.SPEED_LABELS[speedIndex] + ")",
                profile,
                speedIndex
            );
        }
    }

    private void syncCombinedDpad() {
        raw.dpadUp = hatUp || keyDpadUp;
        raw.dpadDown = hatDown || keyDpadDown;
        raw.dpadLeft = hatLeft || keyDpadLeft;
        raw.dpadRight = hatRight || keyDpadRight;
    }

    private void syncCombinedTriggers() {
        raw.l2 = analogL2 > 0.01f ? analogL2 : (keyL2 ? 1f : 0f);
        raw.r2 = analogR2 > 0.01f ? analogR2 : (keyR2 ? 1f : 0f);
    }

    private void dispatchMappedOutput() {
        GamepadMapper.MappedOutput out = GamepadMapper.map(raw, profile, speedIndex);
        String sig = (out.active ? "1" : "0")
            + "|" + out.throttle
            + "|" + out.steering
            + "|" + (out.braking ? "1" : "0")
            + "|" + (out.turboActive ? "1" : "0")
            + "|" + (out.precisionActive ? "1" : "0")
            + "|" + Math.round(out.l2 * 20f)
            + "|" + Math.round(out.r2 * 20f)
            + "|" + Math.round(out.visualThrottle * 50f)
            + "|" + Math.round(out.visualSteering * 50f);

        if (out.active || wasDriving) {
            if (!sig.equals(lastSignature) || out.active != wasDriving) {
                boolean prevDriving = wasDriving;
                wasDriving = out.active;
                lastSignature = out.active ? sig : "";
                if (callback != null) {
                    callback.onDriveOutput(out, prevDriving);
                }
            }
        }
    }

    private void clearRawValues() {
        raw.leftX = 0f;
        raw.leftY = 0f;
        raw.rightX = 0f;
        raw.rightY = 0f;
        raw.l2 = 0f;
        raw.r2 = 0f;
        raw.dpadUp = false;
        raw.dpadDown = false;
        raw.dpadLeft = false;
        raw.dpadRight = false;
        raw.cross = false;
        raw.circle = false;
        raw.square = false;
        raw.triangle = false;
        raw.l1 = false;
        raw.r1 = false;
        raw.options = false;
        hatUp = false;
        hatDown = false;
        hatLeft = false;
        hatRight = false;
        keyDpadUp = false;
        keyDpadDown = false;
        keyDpadLeft = false;
        keyDpadRight = false;
        analogL2 = 0f;
        analogR2 = 0f;
        keyL2 = false;
        keyR2 = false;
    }

    private void ensureDeviceTracked(InputDevice device) {
        if (!isGamepadDevice(device)) {
            return;
        }
        String formatted = formatControllerName(device);
        if (device.getId() != activeDeviceId || !formatted.equals(activeDeviceName)) {
            activeDeviceId = device.getId();
            activeDeviceName = formatted;
            if (callback != null) {
                callback.onControllerConnectionChanged(true, formatted);
            }
        }
    }

    private static boolean isHandledGamepadKey(int keyCode, KeyEvent event) {
        if (!isFromGamepadSource(event.getSource())) {
            return false;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BUTTON_X:
            case KeyEvent.KEYCODE_BUTTON_Y:
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1:
            case KeyEvent.KEYCODE_BUTTON_L2:
            case KeyEvent.KEYCODE_BUTTON_R2:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_BUTTON_THUMBL:
            case KeyEvent.KEYCODE_BUTTON_THUMBR:
                return true;
            default:
                return false;
        }
    }

    public static boolean isGamepadDevice(InputDevice device) {
        if (device == null || device.isVirtual()) {
            return false;
        }
        return isFromGamepadSource(device.getSources());
    }

    private static boolean isFromGamepadSource(int sources) {
        return (sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
            || (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    private static boolean hasAxis(InputDevice device, int axis) {
        return device != null && device.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK) != null;
    }

    private static float getCenteredAxis(MotionEvent event, InputDevice device, int axis) {
        float value = event.getAxisValue(axis);
        if (device != null) {
            InputDevice.MotionRange range = device.getMotionRange(axis, event.getSource());
            if (range != null && Math.abs(value) <= range.getFlat()) {
                return 0f;
            }
        }
        return value;
    }

    private static float readTriggerAxis(MotionEvent event, InputDevice device, int primaryAxis, int fallbackAxis) {
        float valA = hasAxis(device, primaryAxis) ? clamp01(event.getAxisValue(primaryAxis)) : 0f;
        float valB = hasAxis(device, fallbackAxis) ? clamp01(event.getAxisValue(fallbackAxis)) : 0f;
        return Math.max(valA, valB);
    }

    private static float clamp01(float value) {
        if (Float.isNaN(value) || value < 0f) return 0f;
        if (value > 1f) return 1f;
        return value;
    }

    public static String formatControllerName(InputDevice device) {
        if (device == null) {
            return "Oyun Kolu";
        }
        String rawName = device.getName() != null ? device.getName() : "";
        String lower = rawName.toLowerCase(Locale.ROOT);
        if (lower.contains("dualsense") || lower.contains("0ce6") || lower.contains("0df2")) {
            return "PS5 DualSense";
        }
        if (lower.contains("dualshock") || lower.contains("05c4") || lower.contains("09cc")) {
            return "PS4 DualShock";
        }
        if (lower.contains("wireless controller")) {
            return "PS Kol";
        }
        String clean = rawName.trim();
        if (clean.isEmpty()) {
            return "Oyun Kolu";
        }
        return clean.length() > 20 ? clean.substring(0, 18) + "…" : clean;
    }
}
