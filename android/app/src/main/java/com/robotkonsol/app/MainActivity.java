package com.robotkonsol.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.location.LocationManagerCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.robotkonsol.app.bluetooth.BluetoothRobotClient;
import com.robotkonsol.app.bluetooth.RobotConnectionClient;
import com.robotkonsol.app.bluetooth.RobotTransport;
import com.robotkonsol.app.pad.AndroidGamepadController;
import com.robotkonsol.app.pad.DriveSpeedSettings;
import com.robotkonsol.app.pad.GamepadMapper;
import com.robotkonsol.app.protocol.RobotCommand;
import com.robotkonsol.app.ui.DevicePickerDialog;
import com.robotkonsol.app.ui.DualJoystickView;
import com.robotkonsol.app.ui.ResponsiveHeaderLayout;
import com.robotkonsol.app.ui.RobotPadView;

import java.util.ArrayList;
import java.util.List;

/**
 * Çocuklar için sadeleştirilmiş yatay robot kumandası ana ekranı.
 * 4 Tuş Modu ile PlayStation Çift Analog Joystick Modu arasında geçiş yapar.
 */
public class MainActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "robot_konsol_prefs";
    private static final String KEY_LAST_DEVICE_ADDRESS = "last_device_address";
    private static final String KEY_JOYSTICK_MODE = "joystick_mode_enabled";
    private static final String KEY_GAMEPAD_PROFILE = "gamepad_profile";
    private static final String KEY_GAMEPAD_SPEED = "gamepad_speed_index";
    private static final String KEY_SPEED_FORWARD = "speed_forward_percent";
    private static final String KEY_SPEED_REVERSE = "speed_reverse_percent";
    private static final String KEY_SPEED_TURN = "speed_turn_percent";

    private View topHeader;
    private View controlStage;
    private View statusDot;
    private TextView tvConnectionStatus;
    private View btnRenameModule;
    private TextView tvRenameLabel;
    private View btnGamepad;
    private View gamepadDot;
    private TextView tvGamepadStatus;
    private View btnSpeedSettings;
    private TextView tvSpeedStatus;
    private View modeToggleContainer;
    private TextView tvActiveAction;
    private TextView btnModePad;
    private TextView btnModeJoystick;
    private Button btnBluetooth;
    private RobotPadView robotPadView;
    private DualJoystickView dualJoystickView;

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothRobotClient robotClient;
    private AndroidGamepadController gamepadController;
    private GamepadMapper.MappedOutput lastGamepadOutput;
    private DriveSpeedSettings driveSpeedSettings = DriveSpeedSettings.fullPower();
    private BroadcastReceiver bondReceiver;
    private String pendingBondAddress;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private AlertDialog renameWaitDialog;
    private AlertDialog gamepadSettingsDialog;
    private View gamepadDialogView;
    private AlertDialog speedSettingsDialog;
    private View speedDialogView;
    private boolean updatingSpeedDialog = false;

    private boolean pendingOpenPickerAfterPerm = false;
    private boolean isJoystickMode = false;
    private RobotConnectionClient.ConnectionState lastConnectionState = RobotConnectionClient.ConnectionState.DISCONNECTED;
    private String lastDeviceName = "";
    private int cutoutLeft = 0;
    private int cutoutTop = 0;
    private int cutoutRight = 0;
    private int cutoutBottom = 0;
    private ResponsiveHeaderLayout.Spec currentHeaderSpec;

    private final ActivityResultLauncher<String[]> permissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (pendingOpenPickerAfterPerm) {
                    pendingOpenPickerAfterPerm = false;
                    if (hasAllBluetoothPermissions()) {
                        ensureBluetoothEnabledAndOpenPicker();
                    } else {
                        Toast.makeText(this, R.string.error_permission_needed, Toast.LENGTH_LONG).show();
                    }
                }
            });

    private final ActivityResultLauncher<Intent> enableBluetoothLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (bluetoothAdapter != null && bluetoothAdapter.isEnabled()) {
                    openDevicePicker();
                } else {
                    Toast.makeText(this, R.string.error_bt_disabled, Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureFullscreen();
        setContentView(R.layout.activity_main);

        topHeader = findViewById(R.id.topHeader);
        controlStage = findViewById(R.id.controlStage);
        statusDot = findViewById(R.id.statusDot);
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus);
        btnRenameModule = findViewById(R.id.btnRenameModule);
        tvRenameLabel = findViewById(R.id.tvRenameLabel);
        btnGamepad = findViewById(R.id.btnGamepad);
        gamepadDot = findViewById(R.id.gamepadDot);
        tvGamepadStatus = findViewById(R.id.tvGamepadStatus);
        btnSpeedSettings = findViewById(R.id.btnSpeedSettings);
        tvSpeedStatus = findViewById(R.id.tvSpeedStatus);
        modeToggleContainer = findViewById(R.id.modeToggleContainer);
        tvActiveAction = findViewById(R.id.tvActiveAction);
        btnModePad = findViewById(R.id.btnModePad);
        btnModeJoystick = findViewById(R.id.btnModeJoystick);
        btnBluetooth = findViewById(R.id.btnBluetooth);
        robotPadView = findViewById(R.id.robotPadView);
        dualJoystickView = findViewById(R.id.dualJoystickView);

        applyCutoutSafeInsets();
        topHeader.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if ((right - left) != (oldRight - oldLeft)) {
                topHeader.post(this::applyResponsiveHeader);
            }
        });

        BluetoothManager bluetoothManager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        bluetoothAdapter = bluetoothManager != null ? bluetoothManager.getAdapter() : null;

        robotClient = new BluetoothRobotClient(this, bluetoothAdapter, (state, deviceName, errorMessage) -> {
            updateConnectionUi(state, deviceName);
            if (errorMessage != null && !errorMessage.isEmpty()) {
                Toast.makeText(MainActivity.this, errorMessage, Toast.LENGTH_LONG).show();
            }
        });

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        driveSpeedSettings = new DriveSpeedSettings(
                prefs.getInt(KEY_SPEED_FORWARD, DriveSpeedSettings.MAX_PERCENT),
                prefs.getInt(KEY_SPEED_REVERSE, DriveSpeedSettings.MAX_PERCENT),
                prefs.getInt(KEY_SPEED_TURN, DriveSpeedSettings.MAX_PERCENT)
        );
        String savedProfileName = prefs.getString(KEY_GAMEPAD_PROFILE, GamepadMapper.Profile.RACING.name());
        GamepadMapper.Profile savedProfile = GamepadMapper.Profile.DUAL_STICK.name().equals(savedProfileName)
            ? GamepadMapper.Profile.DUAL_STICK
            : GamepadMapper.Profile.RACING;
        int savedSpeedIdx = GamepadMapper.clampSpeedIndex(prefs.getInt(KEY_GAMEPAD_SPEED, 2));

        gamepadController = new AndroidGamepadController(
            this,
            savedProfile,
            savedSpeedIdx,
            new AndroidGamepadController.Callback() {
                @Override
                public void onControllerConnectionChanged(boolean connected, String controllerName) {
                    updateGamepadPill();
                    syncGamepadHud(null);
                    refreshGamepadDialogViews();
                    if (connected) {
                        Toast.makeText(
                            MainActivity.this,
                            controllerName + " bağlandı (Options: Ayarlar)",
                            Toast.LENGTH_SHORT
                        ).show();
                    } else {
                        resetAllControlInputs();
                    }
                }

                @Override
                public void onDriveOutput(GamepadMapper.MappedOutput output, boolean wasDriving) {
                    if (output.active) {
                        lastGamepadOutput = output;
                        if (!wasDriving) {
                            robotPadView.resetTouches();
                            dualJoystickView.resetTouches();
                        }
                        if (!isJoystickMode) {
                            applyControlMode(true, false, true);
                        }
                        int outThrottle = output.throttle;
                        int outSteering = output.steering;
                        if (!output.braking && !output.turboActive) {
                            DriveSpeedSettings.ScaledCommand scaled = driveSpeedSettings.applyToAnalog(outThrottle, outSteering);
                            outThrottle = scaled.throttle;
                            outSteering = scaled.steering;
                        }
                        robotClient.setAnalogCommand(outThrottle, outSteering);
                        String actionLabel = output.braking
                            ? "FREN"
                            : RobotCommand.describeAnalogTurkish(outThrottle, outSteering);
                        updateActiveActionBadge(
                            actionLabel,
                            output.braking || outThrottle != 0 || outSteering != 0
                        );
                        syncGamepadHud(output);
                    } else if (wasDriving) {
                        lastGamepadOutput = null;
                        robotClient.setAnalogCommand(0, 0);
                        updateActiveActionBadge(getString(R.string.action_stop), false);
                        syncGamepadHud(null);
                    }
                }

                @Override
                public void onConfigAction(String toastMessage, GamepadMapper.Profile profile, int speedIndex) {
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                        .edit()
                        .putString(KEY_GAMEPAD_PROFILE, profile.name())
                        .putInt(KEY_GAMEPAD_SPEED, speedIndex)
                        .apply();
                    updateGamepadPill();
                    syncGamepadHud(lastGamepadOutput);
                    refreshGamepadDialogViews();
                    if (toastMessage != null && !toastMessage.isEmpty()) {
                        Toast.makeText(MainActivity.this, toastMessage, Toast.LENGTH_SHORT).show();
                    }
                }

                @Override
                public void onToggleHelp() {
                    if (gamepadSettingsDialog != null && gamepadSettingsDialog.isShowing()) {
                        dismissGamepadSettingsDialog();
                    } else {
                        showGamepadSettingsDialog();
                    }
                }
            }
        );

        robotPadView.setOnCommandChangeListener(commandMask -> {
            if (isJoystickMode)
                return;
            if (driveSpeedSettings.isFullPower()) {
                robotClient.setCommandMask(commandMask);
                updateActiveActionBadge(RobotCommand.describeActionTurkish(commandMask), commandMask != 0);
            } else if (commandMask == 0) {
                robotClient.setAnalogCommand(0, 0);
                updateActiveActionBadge(getString(R.string.action_stop), false);
            } else {
                DriveSpeedSettings.ScaledCommand scaled = driveSpeedSettings.applyToMask(commandMask);
                robotClient.setAnalogCommand(scaled.throttle, scaled.steering);
                updateActiveActionBadge(
                        RobotCommand.describeAnalogTurkish(scaled.throttle, scaled.steering),
                        true);
            }
        });

        dualJoystickView.setOnAnalogCommandListener((throttle, steering) -> {
            if (!isJoystickMode)
                return;
            DriveSpeedSettings.ScaledCommand scaled = driveSpeedSettings.applyToAnalog(throttle, steering);
            robotClient.setAnalogCommand(scaled.throttle, scaled.steering);
            updateActiveActionBadge(
                    RobotCommand.describeAnalogTurkish(scaled.throttle, scaled.steering),
                    scaled.throttle != 0 || scaled.steering != 0);
        });

        btnModePad.setOnClickListener(v -> applyControlMode(false, true, false));
        btnModeJoystick.setOnClickListener(v -> applyControlMode(true, true, false));
        btnRenameModule.setOnClickListener(v -> showRenameDialog());
        btnGamepad.setOnClickListener(v -> showGamepadSettingsDialog());
        btnSpeedSettings.setOnClickListener(v -> {
            resetAllControlInputs();
            showSpeedSettingsDialog();
        });
        btnBluetooth.setOnClickListener(v -> onBluetoothButtonClicked());

        boolean savedJoystickMode = prefs.getBoolean(KEY_JOYSTICK_MODE, false);
        applyControlMode(savedJoystickMode, false, false);
        applyResponsiveHeader();
        updateConnectionUi(RobotConnectionClient.ConnectionState.DISCONNECTED, "");
        updateGamepadPill();
        updateSpeedPill();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (gamepadController != null) {
            gamepadController.start();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (gamepadController != null) {
            gamepadController.stop();
        }
        resetAllControlInputs();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacksAndMessages(null);
        dismissRenameWaitDialog();
        dismissGamepadSettingsDialog();
        dismissSpeedSettingsDialog();
        unregisterBondReceiver();
        if (robotClient != null) {
            robotClient.disconnect();
        }
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        if (gamepadController != null && gamepadController.handleGenericMotionEvent(ev)) {
            return true;
        }
        return super.dispatchGenericMotionEvent(ev);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (gamepadController != null && gamepadController.handleKeyEvent(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void applyControlMode(boolean joystickMode, boolean persist, boolean preserveGamepad) {
        this.isJoystickMode = joystickMode;
        resetAllControlInputs(preserveGamepad);

        robotPadView.setVisibility(joystickMode ? View.GONE : View.VISIBLE);
        dualJoystickView.setVisibility(joystickMode ? View.VISIBLE : View.GONE);

        int activeColor = ContextCompat.getColor(this, R.color.text_primary);
        int idleColor = ContextCompat.getColor(this, R.color.text_secondary);

        if (joystickMode) {
            btnModePad.setBackgroundColor(Color.TRANSPARENT);
            btnModePad.setTextColor(idleColor);
            btnModeJoystick.setBackgroundResource(R.drawable.bg_segment_active);
            btnModeJoystick.setTextColor(activeColor);
        } else {
            btnModePad.setBackgroundResource(R.drawable.bg_segment_active);
            btnModePad.setTextColor(activeColor);
            btnModeJoystick.setBackgroundColor(Color.TRANSPARENT);
            btnModeJoystick.setTextColor(idleColor);
        }

        if (persist) {
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_JOYSTICK_MODE, joystickMode)
                    .apply();
        }
    }

    private void resetAllControlInputs() {
        resetAllControlInputs(false);
    }

    private void resetAllControlInputs(boolean preserveGamepad) {
        if (robotPadView != null) {
            robotPadView.resetTouches();
        }
        if (dualJoystickView != null) {
            dualJoystickView.resetTouches();
        }
        if (!preserveGamepad) {
            lastGamepadOutput = null;
            if (gamepadController != null) {
                gamepadController.clearDriveStateOnly();
            }
            syncGamepadHud(null);
        }
        if (robotClient != null) {
            robotClient.setCommandMask(0);
        }
        if (tvActiveAction != null) {
            updateActiveActionBadge(getString(R.string.action_stop), false);
        }
    }

    private void updateGamepadPill() {
        if (btnGamepad == null || gamepadController == null) {
            return;
        }
        boolean connected = gamepadController.isConnected();
        int dotColor = ContextCompat.getColor(
            this,
            connected ? R.color.status_connected : R.color.text_secondary
        );
        if (gamepadDot.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) gamepadDot.getBackground().mutate()).setColor(dotColor);
        }
        btnGamepad.setAlpha(connected ? 1.0f : 0.7f);
        if (connected) {
            int pct = Math.round(GamepadMapper.SPEED_PRESETS[gamepadController.getSpeedIndex()] * 100f);
            String name = gamepadController.getConnectedName();
            String shortTag = name.startsWith("PS5") ? "PS5" : (name.startsWith("PS4") ? "PS4" : "PS Kol");
            tvGamepadStatus.setText(shortTag + " %" + pct);
        } else {
            tvGamepadStatus.setText(R.string.gamepad_idle_label);
        }
        applyResponsiveHeader();
    }

    private void syncGamepadHud(GamepadMapper.MappedOutput output) {
        if (dualJoystickView == null || gamepadController == null) {
            return;
        }
        if (!gamepadController.isConnected()) {
            dualJoystickView.setExternalState(false, false, 0f, 0f, false, "", 0f, 0f);
            return;
        }
        boolean active = output != null && output.active;
        String profileShort = GamepadMapper.getProfileShortLabel(gamepadController.getProfile());
        int pct = Math.round(GamepadMapper.SPEED_PRESETS[gamepadController.getSpeedIndex()] * 100f);
        String badge;
        if (active && output.braking) {
            badge = "FREN";
        } else if (active && output.turboActive) {
            badge = "TURBO %100";
        } else if (active && output.precisionActive) {
            badge = "HASSAS %50";
        } else {
            badge = "Hız %" + pct;
        }
        dualJoystickView.setExternalState(
            true,
            active,
            active ? output.visualThrottle : 0f,
            active ? output.visualSteering : 0f,
            active && output.braking,
            "PS: " + profileShort + " • " + badge,
            active ? output.l2 : 0f,
            active ? output.r2 : 0f
        );
    }

    private void showGamepadSettingsDialog() {
        dismissGamepadSettingsDialog();
        gamepadDialogView = LayoutInflater.from(this).inflate(R.layout.dialog_gamepad_settings, null);

        gamepadDialogView.findViewById(R.id.btnProfileRacing).setOnClickListener(v -> {
            gamepadController.setProfile(GamepadMapper.Profile.RACING);
            refreshGamepadDialogViews();
        });
        gamepadDialogView.findViewById(R.id.btnProfileDualStick).setOnClickListener(v -> {
            gamepadController.setProfile(GamepadMapper.Profile.DUAL_STICK);
            refreshGamepadDialogViews();
        });
        gamepadDialogView.findViewById(R.id.btnSpeedSlow).setOnClickListener(v -> {
            gamepadController.setSpeedIndex(0);
            refreshGamepadDialogViews();
        });
        gamepadDialogView.findViewById(R.id.btnSpeedMedium).setOnClickListener(v -> {
            gamepadController.setSpeedIndex(1);
            refreshGamepadDialogViews();
        });
        gamepadDialogView.findViewById(R.id.btnSpeedFull).setOnClickListener(v -> {
            gamepadController.setSpeedIndex(2);
            refreshGamepadDialogViews();
        });

        refreshGamepadDialogViews();

        gamepadSettingsDialog = new AlertDialog.Builder(this)
            .setTitle(R.string.gamepad_dialog_title)
            .setView(gamepadDialogView)
            .setPositiveButton(R.string.dialog_close, (d, w) -> dismissGamepadSettingsDialog())
            .setOnDismissListener(d -> {
                gamepadDialogView = null;
                gamepadSettingsDialog = null;
            })
            .show();
    }

    private void refreshGamepadDialogViews() {
        if (gamepadDialogView == null || gamepadController == null) {
            return;
        }
        TextView tvStatus = gamepadDialogView.findViewById(R.id.tvGamepadDialogStatus);
        if (gamepadController.isConnected()) {
            tvStatus.setText(getString(R.string.gamepad_dialog_hint_connected, gamepadController.getConnectedName()));
        } else {
            tvStatus.setText(R.string.gamepad_dialog_hint_disconnected);
        }

        int activeColor = ContextCompat.getColor(this, R.color.text_primary);
        int idleColor = ContextCompat.getColor(this, R.color.text_secondary);

        TextView btnRacing = gamepadDialogView.findViewById(R.id.btnProfileRacing);
        TextView btnDual = gamepadDialogView.findViewById(R.id.btnProfileDualStick);
        boolean isRacing = gamepadController.getProfile() == GamepadMapper.Profile.RACING;
        styleDialogChip(btnRacing, isRacing, activeColor, idleColor);
        styleDialogChip(btnDual, !isRacing, activeColor, idleColor);

        int spdIdx = gamepadController.getSpeedIndex();
        styleDialogChip(gamepadDialogView.findViewById(R.id.btnSpeedSlow), spdIdx == 0, activeColor, idleColor);
        styleDialogChip(gamepadDialogView.findViewById(R.id.btnSpeedMedium), spdIdx == 1, activeColor, idleColor);
        styleDialogChip(gamepadDialogView.findViewById(R.id.btnSpeedFull), spdIdx == 2, activeColor, idleColor);
    }

    private static void styleDialogChip(TextView chip, boolean selected, int activeColor, int idleColor) {
        if (chip == null) return;
        chip.setBackgroundResource(selected ? R.drawable.bg_segment_active : R.drawable.bg_pill);
        chip.setTextColor(selected ? activeColor : idleColor);
    }

    private void dismissGamepadSettingsDialog() {
        if (gamepadSettingsDialog != null && gamepadSettingsDialog.isShowing()) {
            gamepadSettingsDialog.dismiss();
        }
        gamepadSettingsDialog = null;
        gamepadDialogView = null;
    }

    private void updateSpeedPill() {
        if (btnSpeedSettings == null || tvSpeedStatus == null) {
            return;
        }
        boolean tuned = !driveSpeedSettings.isFullPower();
        tvSpeedStatus.setText(driveSpeedSettings.formatPillLabel());
        btnSpeedSettings.setBackgroundResource(tuned ? R.drawable.bg_segment_active : R.drawable.bg_pill);
        tvSpeedStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
    }

    private void applyDriveSpeedSettings(DriveSpeedSettings next) {
        driveSpeedSettings = next != null ? next : DriveSpeedSettings.fullPower();
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putInt(KEY_SPEED_FORWARD, driveSpeedSettings.forwardPercent)
                .putInt(KEY_SPEED_REVERSE, driveSpeedSettings.reversePercent)
                .putInt(KEY_SPEED_TURN, driveSpeedSettings.turnPercent)
                .apply();
        updateSpeedPill();
        refreshSpeedDialogViews();
    }

    private void showSpeedSettingsDialog() {
        dismissSpeedSettingsDialog();
        speedDialogView = LayoutInflater.from(this).inflate(R.layout.dialog_speed_settings, null);

        speedDialogView.findViewById(R.id.btnSpeedPresetPrecision).setOnClickListener(
                v -> applyDriveSpeedSettings(DriveSpeedSettings.fromPreset(DriveSpeedSettings.Preset.PRECISION)));
        speedDialogView.findViewById(R.id.btnSpeedPresetBalanced).setOnClickListener(
                v -> applyDriveSpeedSettings(DriveSpeedSettings.fromPreset(DriveSpeedSettings.Preset.BALANCED)));
        speedDialogView.findViewById(R.id.btnSpeedPresetFull).setOnClickListener(
                v -> applyDriveSpeedSettings(DriveSpeedSettings.fromPreset(DriveSpeedSettings.Preset.FULL)));

        SeekBar seekForward = speedDialogView.findViewById(R.id.seekForwardSpeed);
        SeekBar seekReverse = speedDialogView.findViewById(R.id.seekReverseSpeed);
        SeekBar seekTurn = speedDialogView.findViewById(R.id.seekTurnSpeed);

        seekForward.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && !updatingSpeedDialog) {
                    applyDriveSpeedSettings(driveSpeedSettings.withForward(DriveSpeedSettings.progressToPercent(progress)));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        seekReverse.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && !updatingSpeedDialog) {
                    applyDriveSpeedSettings(driveSpeedSettings.withReverse(DriveSpeedSettings.progressToPercent(progress)));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        seekTurn.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && !updatingSpeedDialog) {
                    applyDriveSpeedSettings(driveSpeedSettings.withTurn(DriveSpeedSettings.progressToPercent(progress)));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        refreshSpeedDialogViews();

        speedSettingsDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.speed_dialog_title)
                .setView(speedDialogView)
                .setNeutralButton(R.string.speed_reset_full, (d, w) -> applyDriveSpeedSettings(DriveSpeedSettings.fullPower()))
                .setPositiveButton(R.string.dialog_ok, (d, w) -> dismissSpeedSettingsDialog())
                .setOnDismissListener(d -> {
                    speedDialogView = null;
                    speedSettingsDialog = null;
                })
                .show();
    }

    private void refreshSpeedDialogViews() {
        if (speedDialogView == null) {
            return;
        }
        updatingSpeedDialog = true;
        try {
            int activeColor = ContextCompat.getColor(this, R.color.text_primary);
            int idleColor = ContextCompat.getColor(this, R.color.text_secondary);
            DriveSpeedSettings.Preset activePreset = driveSpeedSettings.matchingPreset();

            styleDialogChip(
                    speedDialogView.findViewById(R.id.btnSpeedPresetPrecision),
                    activePreset == DriveSpeedSettings.Preset.PRECISION,
                    activeColor,
                    idleColor
            );
            styleDialogChip(
                    speedDialogView.findViewById(R.id.btnSpeedPresetBalanced),
                    activePreset == DriveSpeedSettings.Preset.BALANCED,
                    activeColor,
                    idleColor
            );
            styleDialogChip(
                    speedDialogView.findViewById(R.id.btnSpeedPresetFull),
                    activePreset == DriveSpeedSettings.Preset.FULL,
                    activeColor,
                    idleColor
            );

            TextView tvForward = speedDialogView.findViewById(R.id.tvForwardSpeedValue);
            TextView tvReverse = speedDialogView.findViewById(R.id.tvReverseSpeedValue);
            TextView tvTurn = speedDialogView.findViewById(R.id.tvTurnSpeedValue);

            tvForward.setText("%" + driveSpeedSettings.forwardPercent);
            tvReverse.setText("%" + driveSpeedSettings.reversePercent);
            tvTurn.setText("%" + driveSpeedSettings.turnPercent);

            SeekBar seekForward = speedDialogView.findViewById(R.id.seekForwardSpeed);
            SeekBar seekReverse = speedDialogView.findViewById(R.id.seekReverseSpeed);
            SeekBar seekTurn = speedDialogView.findViewById(R.id.seekTurnSpeed);

            int fProg = DriveSpeedSettings.percentToProgress(driveSpeedSettings.forwardPercent);
            int rProg = DriveSpeedSettings.percentToProgress(driveSpeedSettings.reversePercent);
            int tProg = DriveSpeedSettings.percentToProgress(driveSpeedSettings.turnPercent);

            if (seekForward.getProgress() != fProg) {
                seekForward.setProgress(fProg);
            }
            if (seekReverse.getProgress() != rProg) {
                seekReverse.setProgress(rProg);
            }
            if (seekTurn.getProgress() != tProg) {
                seekTurn.setProgress(tProg);
            }
        } finally {
            updatingSpeedDialog = false;
        }
    }

    private void dismissSpeedSettingsDialog() {
        if (speedSettingsDialog != null && speedSettingsDialog.isShowing()) {
            speedSettingsDialog.dismiss();
        }
        speedSettingsDialog = null;
        speedDialogView = null;
    }

    private void updateActiveActionBadge(String text, boolean active) {
        tvActiveAction.setText(text);
        int actionColor = ContextCompat.getColor(
                this,
                active ? R.color.text_primary : R.color.text_secondary);
        tvActiveAction.setTextColor(actionColor);
    }

    private void configureFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(),
                getWindow().getDecorView());
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        controller.hide(WindowInsetsCompat.Type.systemBars());
    }

    private void applyCutoutSafeInsets() {
        View root = findViewById(R.id.rootContainer);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            cutoutLeft = cutout.left;
            cutoutTop = cutout.top;
            cutoutRight = cutout.right;
            cutoutBottom = cutout.bottom;
            applySafePaddingAndHeader();
            return insets;
        });
    }

    private void applySafePaddingAndHeader() {
        if (controlStage != null) {
            if (controlStage.getPaddingLeft() != cutoutLeft
                    || controlStage.getPaddingRight() != cutoutRight
                    || controlStage.getPaddingBottom() != cutoutBottom) {
                controlStage.setPadding(cutoutLeft, 0, cutoutRight, cutoutBottom);
            }
        }
        applyResponsiveHeader();
    }

    private void applyResponsiveHeader() {
        if (topHeader == null) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        if (density <= 0f) {
            density = 1f;
        }
        int totalWidthPx = topHeader.getWidth();
        if (totalWidthPx <= 0) {
            totalWidthPx = getResources().getDisplayMetrics().widthPixels;
        }
        int usablePx = Math.max(0, totalWidthPx - cutoutLeft - cutoutRight);
        float usableWidthDp = usablePx / density;
        float fontScale = getResources().getConfiguration().fontScale;
        boolean gamepadConnected = gamepadController != null && gamepadController.isConnected();

        ResponsiveHeaderLayout.Spec spec = ResponsiveHeaderLayout.resolve(
                usableWidthDp,
                fontScale,
                gamepadConnected
        );

        int padH = dpToPx(spec.horizontalPaddingDp);
        int padL = cutoutLeft + padH;
        int padT = cutoutTop + dpToPx(6);
        int padR = cutoutRight + padH;
        int padB = dpToPx(6);
        if (topHeader.getPaddingLeft() != padL
                || topHeader.getPaddingTop() != padT
                || topHeader.getPaddingRight() != padR
                || topHeader.getPaddingBottom() != padB) {
            topHeader.setPadding(padL, padT, padR, padB);
        }

        boolean tierChanged = currentHeaderSpec == null || currentHeaderSpec.tier != spec.tier
                || currentHeaderSpec.showActionBadge != spec.showActionBadge
                || currentHeaderSpec.showGamepadLabel != spec.showGamepadLabel
                || currentHeaderSpec.showRenameLabel != spec.showRenameLabel
                || currentHeaderSpec.useShortBluetoothLabel != spec.useShortBluetoothLabel
                || currentHeaderSpec.useShortStatusLabel != spec.useShortStatusLabel;
        currentHeaderSpec = spec;

        if (tvRenameLabel != null) {
            tvRenameLabel.setVisibility(spec.showRenameLabel ? View.VISIBLE : View.GONE);
            if (spec.showRenameLabel) {
                tvRenameLabel.setText(spec.useShortRenameLabel
                        ? R.string.rename_button_short
                        : R.string.rename_button_label);
            }
        }
        if (tvGamepadStatus != null) {
            tvGamepadStatus.setVisibility(spec.showGamepadLabel ? View.VISIBLE : View.GONE);
        }
        if (tvActiveAction != null) {
            tvActiveAction.setVisibility(spec.showActionBadge ? View.VISIBLE : View.GONE);
        }

        int gapPx = dpToPx(spec.itemGapDp);
        View[] spacedViews = new View[] {
                btnRenameModule,
                btnGamepad,
                btnSpeedSettings,
                modeToggleContainer,
                tvActiveAction,
                btnBluetooth
        };
        for (View child : spacedViews) {
            if (child != null && child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) child.getLayoutParams();
                if (lp.getMarginStart() != gapPx) {
                    lp.setMarginStart(gapPx);
                    child.setLayoutParams(lp);
                }
            }
        }

        if (tierChanged) {
            renderConnectionTexts();
        }
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private void onBluetoothButtonClicked() {
        resetAllControlInputs();
        if (bluetoothAdapter == null) {
            Toast.makeText(this, R.string.error_no_bluetooth, Toast.LENGTH_LONG).show();
            return;
        }

        RobotConnectionClient.ConnectionState state = robotClient.getState();
        if (state == RobotConnectionClient.ConnectionState.CONNECTED
                || state == RobotConnectionClient.ConnectionState.CONNECTING) {
            confirmAndDisconnect();
            return;
        }

        if (!hasAllBluetoothPermissions()) {
            pendingOpenPickerAfterPerm = true;
            requestAllBluetoothPermissions();
            return;
        }

        ensureBluetoothEnabledAndOpenPicker();
    }

    private void confirmAndDisconnect() {
        String name = robotClient.getConnectedDeviceName();
        String label = (name != null && !name.isEmpty()) ? name : "Robot";
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_disconnect_title)
                .setMessage(getString(R.string.dialog_disconnect_message, label))
                .setPositiveButton(R.string.yes, (d, which) -> {
                    resetAllControlInputs();
                    robotClient.disconnect();
                })
                .setNegativeButton(R.string.no, null)
                .show();
    }

    @SuppressLint("MissingPermission")
    private void ensureBluetoothEnabledAndOpenPicker() {
        if (!bluetoothAdapter.isEnabled()) {
            Intent enableIntent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
            enableBluetoothLauncher.launch(enableIntent);
            return;
        }
        openDevicePicker();
    }

    private void openDevicePicker() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm != null && !LocationManagerCompat.isLocationEnabled(lm)) {
                Toast.makeText(this, R.string.location_hint_legacy, Toast.LENGTH_LONG).show();
            }
        }

        String lastAddress = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getString(KEY_LAST_DEVICE_ADDRESS, "");

        DevicePickerDialog picker = new DevicePickerDialog(
                this,
                bluetoothAdapter,
                lastAddress,
                new DevicePickerDialog.Callback() {
                    @Override
                    public void onDeviceSelected(BluetoothDevice device, RobotTransport transport) {
                        connectToSelectedDevice(device, transport);
                    }

                    @Override
                    public void onOpenBluetoothSettings() {
                        startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                    }
                });
        picker.show();
    }

    @SuppressLint("MissingPermission")
    private void connectToSelectedDevice(BluetoothDevice device, RobotTransport transport) {
        if (device == null) {
            return;
        }
        saveLastDeviceAddress(device.getAddress());

        if (transport == RobotTransport.BLE) {
            robotClient.connect(device, RobotTransport.BLE);
            return;
        }

        int bondState;
        try {
            bondState = device.getBondState();
        } catch (SecurityException e) {
            Toast.makeText(this, R.string.error_permission_needed, Toast.LENGTH_LONG).show();
            return;
        }

        if (bondState == BluetoothDevice.BOND_BONDED) {
            robotClient.connect(device, RobotTransport.CLASSIC);
        } else {
            registerBondReceiver(device.getAddress());
            Toast.makeText(this, R.string.pairing_started, Toast.LENGTH_LONG).show();
            boolean started = device.createBond();
            if (!started) {
                unregisterBondReceiver();
                robotClient.connect(device, RobotTransport.CLASSIC);
            }
        }
    }

    private void registerBondReceiver(String targetAddress) {
        unregisterBondReceiver();
        pendingBondAddress = targetAddress;
        bondReceiver = new BroadcastReceiver() {
            @SuppressLint("MissingPermission")
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(intent.getAction())) {
                    return;
                }
                BluetoothDevice device = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        ? intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
                        : intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (device == null || pendingBondAddress == null
                        || !pendingBondAddress.equalsIgnoreCase(device.getAddress())) {
                    return;
                }
                int state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
                if (state == BluetoothDevice.BOND_BONDED) {
                    unregisterBondReceiver();
                    robotClient.connect(device, RobotTransport.CLASSIC);
                } else if (state == BluetoothDevice.BOND_NONE) {
                    unregisterBondReceiver();
                }
            }
        };
        registerReceiver(bondReceiver, new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED));
    }

    private void unregisterBondReceiver() {
        pendingBondAddress = null;
        if (bondReceiver != null) {
            try {
                unregisterReceiver(bondReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            bondReceiver = null;
        }
    }

    private void saveLastDeviceAddress(String address) {
        if (address == null) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        prefs.edit().putString(KEY_LAST_DEVICE_ADDRESS, address).apply();
    }

    private void showRenameDialog() {
        if (robotClient.getState() != RobotConnectionClient.ConnectionState.CONNECTED) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.rename_need_connection_title)
                    .setMessage(R.string.rename_need_connection_message)
                    .setPositiveButton(R.string.btn_connect, (d, which) -> onBluetoothButtonClicked())
                    .setNegativeButton(R.string.dialog_close, null)
                    .show();
            return;
        }
        resetAllControlInputs();

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_rename_module, null);
        EditText etName = dialogView.findViewById(R.id.etModuleName);
        TextView tvPreview = dialogView.findViewById(R.id.tvSanitizedPreview);

        String initial = RobotCommand.sanitizeBluetoothName(robotClient.getConnectedDeviceName());
        etName.setText(initial);
        etName.setSelection(initial.length());
        updateRenamePreview(tvPreview, initial);

        etName.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateRenamePreview(tvPreview, s.toString());
            }
        });

        new AlertDialog.Builder(this)
                .setTitle(R.string.rename_dialog_title)
                .setView(dialogView)
                .setPositiveButton(R.string.rename_confirm, (d, which) -> {
                    String clean = RobotCommand.sanitizeBluetoothName(etName.getText().toString());
                    if (clean.isEmpty()) {
                        Toast.makeText(this, R.string.rename_invalid_empty, Toast.LENGTH_LONG).show();
                        return;
                    }
                    startModuleRename(clean);
                })
                .setNegativeButton(R.string.rename_cancel, null)
                .show();
    }

    private void updateRenamePreview(TextView tvPreview, String rawText) {
        String clean = RobotCommand.sanitizeBluetoothName(rawText);
        if (clean.isEmpty()) {
            tvPreview.setText(R.string.rename_invalid_empty);
            tvPreview.setTextColor(ContextCompat.getColor(this, R.color.status_connecting));
        } else {
            tvPreview.setText(getString(R.string.rename_preview_format, clean));
            tvPreview.setTextColor(ContextCompat.getColor(this, R.color.status_connected));
        }
    }

    private void startModuleRename(String cleanName) {
        robotClient.renameModule(cleanName, new RobotConnectionClient.RenameCallback() {
            @Override
            public void onRenameSent(String sentName) {
                showRenameWaitAndRescan(sentName);
            }

            @Override
            public void onRenameFailed(String errorMessage) {
                Toast.makeText(MainActivity.this, errorMessage, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showRenameWaitAndRescan(String newName) {
        dismissRenameWaitDialog();
        renameWaitDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.rename_dialog_title)
                .setMessage(getString(R.string.rename_in_progress, newName))
                .setCancelable(false)
                .show();

        uiHandler.postDelayed(() -> {
            dismissRenameWaitDialog();
            if (!isFinishing() && !isDestroyed()
                    && bluetoothAdapter != null && bluetoothAdapter.isEnabled()
                    && hasAllBluetoothPermissions()) {
                openDevicePicker();
            }
        }, 3500L);
    }

    private void dismissRenameWaitDialog() {
        if (renameWaitDialog != null && renameWaitDialog.isShowing()) {
            renameWaitDialog.dismiss();
        }
        renameWaitDialog = null;
    }

    private void updateConnectionUi(RobotConnectionClient.ConnectionState state, String deviceName) {
        lastConnectionState = state != null ? state : RobotConnectionClient.ConnectionState.DISCONNECTED;
        lastDeviceName = deviceName != null ? deviceName : "";

        int dotColor;
        switch (lastConnectionState) {
            case CONNECTED:
                dotColor = ContextCompat.getColor(this, R.color.status_connected);
                btnRenameModule.setAlpha(1.0f);
                setButtonBackgroundColor(btnBluetooth, ContextCompat.getColor(this, R.color.danger_button));
                break;
            case CONNECTING:
                dotColor = ContextCompat.getColor(this, R.color.status_connecting);
                btnRenameModule.setAlpha(0.6f);
                setButtonBackgroundColor(btnBluetooth, ContextCompat.getColor(this, R.color.status_connecting));
                break;
            case DISCONNECTED:
            default:
                dotColor = ContextCompat.getColor(this, R.color.status_disconnected);
                btnRenameModule.setAlpha(0.6f);
                setButtonBackgroundColor(btnBluetooth, ContextCompat.getColor(this, R.color.accent_blue));
                break;
        }

        renderConnectionTexts();

        if (statusDot.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) statusDot.getBackground().mutate()).setColor(dotColor);
        }
    }

    private void renderConnectionTexts() {
        if (tvConnectionStatus == null || btnBluetooth == null) {
            return;
        }
        boolean shortStatus = currentHeaderSpec != null && currentHeaderSpec.useShortStatusLabel;
        boolean shortBt = currentHeaderSpec != null && currentHeaderSpec.useShortBluetoothLabel;

        switch (lastConnectionState) {
            case CONNECTED:
                tvConnectionStatus.setText(shortStatus
                        ? lastDeviceName
                        : getString(R.string.status_connected, lastDeviceName));
                btnBluetooth.setText(shortBt ? R.string.btn_disconnect_short : R.string.btn_disconnect);
                break;
            case CONNECTING:
                tvConnectionStatus.setText(getString(R.string.status_connecting, lastDeviceName));
                btnBluetooth.setText(shortBt ? R.string.btn_disconnect_short : R.string.btn_disconnect);
                break;
            case DISCONNECTED:
            default:
                tvConnectionStatus.setText(shortStatus
                        ? R.string.status_disconnected_short
                        : R.string.status_disconnected);
                btnBluetooth.setText(shortBt ? R.string.btn_connect_short : R.string.btn_connect);
                break;
        }
    }

    private void setButtonBackgroundColor(View view, int color) {
        if (view.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) view.getBackground().mutate()).setColor(color);
        }
    }

    private boolean hasAllBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ContextCompat.checkSelfPermission(this,
                    Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                    && ContextCompat.checkSelfPermission(this,
                            Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
        }
        return ContextCompat.checkSelfPermission(this,
                Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestAllBluetoothPermissions() {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this,
                    Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (ContextCompat.checkSelfPermission(this,
                    Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_SCAN);
            }
        } else if (ContextCompat.checkSelfPermission(this,
                Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }

        if (!needed.isEmpty()) {
            permissionLauncher.launch(needed.toArray(new String[0]));
        }
    }
}
