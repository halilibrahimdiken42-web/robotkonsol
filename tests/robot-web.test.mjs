import test from 'node:test';
import assert from 'node:assert/strict';

import {
    ANALOG_HEADER,
    ANALOG_MAX_VALUE,
    BIT_DOWN,
    BIT_LEFT,
    BIT_RIGHT,
    BIT_UP,
    DABBLE_START_OF_FRAME,
    PACKET_HEADER,
    PACKET_KEY,
    RENAME_HEADER,
    RENAME_KEY,
    describeActionTurkish,
    describeAnalogTurkish,
    encodeAnalogDualPacket,
    encodeAnalogPacket,
    encodeDabbleGamePadPacket,
    encodeDualPacket,
    encodePacket,
    encodeRenamePacket,
    sanitizeBluetoothName,
    sanitizeMask,
    toMask
} from '../js/protocol.js';

import {
    ControlPadTracker,
    DualJoystickTracker,
    HM10_CHAR_UUID,
    HM10_SERVICE_UUID,
    NORDIC_RX_CHAR_UUID,
    NORDIC_SERVICE_UUID,
    PadButton,
    normalizeBleUuid,
    selectWritableCharacteristic
} from '../js/control-logic.js';

import {
    GamepadProfile,
    STICK_DEADZONE,
    STICK_EXPO,
    applyDeadzoneAndExpo,
    extractRawGamepadInput,
    mapGamepadState,
    processEdgeButtons
} from '../js/gamepad-controller.js';

import {
    DEFAULT_SPEED_SETTINGS,
    MAX_SPEED_PERCENT,
    MIN_SPEED_PERCENT,
    SPEED_TUNING_PRESETS,
    applySpeedToAnalog,
    applySpeedToMask,
    clampSpeedPercent,
    formatSpeedPillLabel,
    isFullPowerSettings,
    matchingSpeedPreset,
    normalizeSpeedSettings
} from '../js/speed-settings.js';

import { ConnectionState, WebBleRobotClient } from '../js/ble-client.js';

test('toMask and sanitizeMask encode valid combinations and cancel opposites', () => {
    assert.equal(toMask(false, false, false, false), 0x00);
    assert.equal(toMask(true, false, false, false), BIT_UP);
    assert.equal(toMask(false, true, false, false), BIT_DOWN);
    assert.equal(toMask(false, false, true, false), BIT_LEFT);
    assert.equal(toMask(false, false, false, true), BIT_RIGHT);
    assert.equal(toMask(true, false, true, false), BIT_UP | BIT_LEFT);
    assert.equal(toMask(false, true, false, true), BIT_DOWN | BIT_RIGHT);

    assert.equal(toMask(true, true, false, false), 0x00);
    assert.equal(toMask(true, true, true, false), BIT_LEFT);
    assert.equal(sanitizeMask(0xF9), BIT_UP | BIT_RIGHT);
    assert.equal(sanitizeMask(0xFF), 0x00);
});

test('encodePacket, encodeAnalogPacket, and Dabble packets never collide on headers', () => {
    for (let mask = 0; mask <= 0x0F; mask++) {
        const clean = sanitizeMask(mask);
        const pkt = encodePacket(mask);
        assert.deepEqual(Array.from(pkt), [PACKET_HEADER, clean, clean ^ PACKET_KEY]);
        assert.notEqual(pkt[1], PACKET_HEADER);
        assert.notEqual(pkt[2], PACKET_HEADER);
        assert.notEqual(pkt[1], ANALOG_HEADER);
        assert.notEqual(pkt[2], RENAME_HEADER);
    }

    assert.deepEqual(
        Array.from(encodeAnalogPacket(0, 0)),
        [ANALOG_HEADER, 60, 60, 0x35]
    );
    assert.deepEqual(
        Array.from(encodeAnalogPacket(-999, 999)),
        Array.from(encodeAnalogPacket(-60, 60))
    );

    for (let t = -60; t <= 60; t += 5) {
        for (let s = -60; s <= 60; s += 5) {
            const pkt = encodeAnalogPacket(t, s);
            assert.equal(pkt.length, 4);
            assert.equal(pkt[0], ANALOG_HEADER);
            for (let i = 1; i < 4; i++) {
                assert.ok(pkt[i] <= 0x7F);
            }
        }
    }

    assert.deepEqual(
        Array.from(encodeDabbleGamePadPacket(BIT_UP | BIT_LEFT)),
        [DABBLE_START_OF_FRAME, 0x01, 0x01, 0x01, 0x02, 0x20, 0x01, 0x00]
    );
    assert.deepEqual(
        Array.from(encodeDualPacket(BIT_UP | BIT_RIGHT)),
        [0xAA, 0x09, 0x53, 0xFF, 0x01, 0x01, 0x01, 0x02, 0x08, 0x01, 0x00]
    );

    const analogCombined = encodeAnalogDualPacket(30, -60);
    assert.equal(analogCombined.length, 12);
    assert.equal(analogCombined[0], ANALOG_HEADER);
    assert.equal(analogCombined[4], DABBLE_START_OF_FRAME);
});

test('sanitizeBluetoothName and encodeRenamePacket match Arduino protocol', () => {
    assert.equal(sanitizeBluetoothName('Çınar Güçlü Şahin'), 'Cinar_Guclu');
    assert.equal(sanitizeBluetoothName('  TAKIM-01!@#=  '), 'TAKIM-01');
    assert.equal(sanitizeBluetoothName('   ===   '), '');

    const pkt = encodeRenamePacket('ROBO_1');
    assert.equal(pkt.length, 9);
    assert.equal(pkt[0], RENAME_HEADER);
    assert.equal(pkt[1], 6);
    assert.equal(pkt[2], 'R'.charCodeAt(0));
    assert.equal(pkt[7], '1'.charCodeAt(0));

    let chk = 6 ^ RENAME_KEY;
    for (let i = 2; i < 8; i++) {
        chk ^= pkt[i];
    }
    assert.equal(pkt[8], chk & 0x7F);

    assert.throws(() => encodeRenamePacket('   @@@   '));
});

test('Turkish action descriptions format digital and analog states', () => {
    assert.equal(describeActionTurkish(0), 'DUR');
    assert.equal(describeActionTurkish(BIT_UP | BIT_LEFT), 'İLERİ + SOL');
    assert.equal(describeActionTurkish(BIT_DOWN | BIT_RIGHT), 'GERİ + SAĞ');

    assert.equal(describeAnalogTurkish(0, 0), 'DUR');
    assert.equal(describeAnalogTurkish(60, 0), '%100 İLERİ');
    assert.equal(describeAnalogTurkish(-30, -45), '%50 GERİ + SOL');
    assert.equal(describeAnalogTurkish(0, 60), '%100 SAĞ');
});

test('ControlPadTracker handles multi-touch curved turns and release', () => {
    const pad = new ControlPadTracker();
    assert.equal(pad.onPointerDown(0, PadButton.UP), BIT_UP);
    assert.equal(pad.onPointerDown(1, PadButton.RIGHT), BIT_UP | BIT_RIGHT);
    assert.equal(pad.onPointerMove(1, PadButton.LEFT), BIT_UP | BIT_LEFT);
    assert.equal(pad.onPointerUp(0), BIT_LEFT);
    assert.equal(pad.onPointerUp(1), 0);

    pad.onPointerDown(2, PadButton.DOWN);
    pad.onPointerDown(3, PadButton.RIGHT);
    assert.equal(pad.clearAll(), 0);
    assert.equal(pad.getCommandMask(), 0);
});

test('DualJoystickTracker tracks independent sticks and enforces deadzone', () => {
    const sticks = new DualJoystickTracker();
    sticks.setGeometry(200, 200, 600, 200, 100, 400);

    assert.equal(sticks.onPointerDown(0, 200, 100), true);
    assert.equal(sticks.throttle, ANALOG_MAX_VALUE);
    assert.equal(sticks.steering, 0);

    assert.equal(sticks.onPointerDown(1, 657, 200), true);
    assert.equal(sticks.steering, 30);

    // Aynı yarıdaki ikinci parmak aktif kolu çalmamalı
    assert.equal(sticks.onPointerDown(2, 210, 300), false);
    assert.equal(sticks.throttle, ANALOG_MAX_VALUE);

    // Sol parmak kalkınca yalnızca gaz sıfırlanmalı
    sticks.onPointerUp(0);
    assert.equal(sticks.throttle, 0);
    assert.equal(sticks.steering, 30);

    // Deadzone içi (%10 sapma < %14) motor komutu üretmemeli
    assert.equal(sticks.onPointerDown(4, 200, 190), true);
    assert.equal(sticks.throttle, 0);

    sticks.clearAll();
    assert.equal(sticks.throttle, 0);
    assert.equal(sticks.steering, 0);
});

test('selectWritableCharacteristic resolves HM-10 FFE1 and fallbacks accurately', () => {
    assert.equal(normalizeBleUuid('ffe0'), HM10_SERVICE_UUID);
    assert.equal(normalizeBleUuid('0xFFE1'), HM10_CHAR_UUID);

    const gap = {
        serviceUuid: '00001800-0000-1000-8000-00805f9b34fb',
        characteristicUuid: '00002a00-0000-1000-8000-00805f9b34fb',
        properties: { write: true }
    };
    const nordic = {
        serviceUuid: NORDIC_SERVICE_UUID,
        characteristicUuid: NORDIC_RX_CHAR_UUID,
        properties: { write: true }
    };
    const hm10 = {
        serviceUuid: HM10_SERVICE_UUID,
        characteristicUuid: HM10_CHAR_UUID,
        properties: { writeWithoutResponse: true, write: true }
    };

    assert.equal(selectWritableCharacteristic([gap, nordic, hm10]), hm10);
    assert.equal(selectWritableCharacteristic([gap, nordic]), nordic);
    assert.equal(selectWritableCharacteristic([gap]), null);
});

test('applyDeadzoneAndExpo enforces deadzone, monotonic expo shaping, and ±1 bounds', () => {
    assert.equal(applyDeadzoneAndExpo(0, STICK_DEADZONE, STICK_EXPO), 0);
    assert.equal(applyDeadzoneAndExpo(0.10, STICK_DEADZONE, STICK_EXPO), 0);
    assert.equal(applyDeadzoneAndExpo(-0.13, STICK_DEADZONE, STICK_EXPO), 0);

    const low = applyDeadzoneAndExpo(0.35, STICK_DEADZONE, STICK_EXPO);
    const mid = applyDeadzoneAndExpo(0.65, STICK_DEADZONE, STICK_EXPO);
    assert.ok(low > 0 && low < 0.25);
    assert.ok(mid > low && mid < 0.65);

    assert.equal(applyDeadzoneAndExpo(1.5, STICK_DEADZONE, STICK_EXPO), 1);
    assert.equal(applyDeadzoneAndExpo(-1.5, STICK_DEADZONE, STICK_EXPO), -1);
});

test('mapGamepadState supports RACING and DUAL_STICK profiles, triggers, and D-Pad priority', () => {
    const fwd = mapGamepadState({ r2: 1, l2: 0 }, { profile: GamepadProfile.RACING, speedIndex: 2 });
    assert.equal(fwd.active, true);
    assert.equal(fwd.throttle, ANALOG_MAX_VALUE);
    assert.equal(fwd.steering, 0);

    const rev = mapGamepadState({ r2: 0, l2: 1 }, { profile: GamepadProfile.RACING, speedIndex: 2 });
    assert.equal(rev.throttle, -ANALOG_MAX_VALUE);

    const net = mapGamepadState({ r2: 0.8, l2: 0.8 }, { profile: GamepadProfile.RACING, speedIndex: 2 });
    assert.equal(net.throttle, 0);

    // RACING: Yalnızca sol çubuk X (leftX) yön verir; leftY ve rightX karışmaz
    const leftSteerRacing = mapGamepadState(
        { r2: 1, leftX: -1, leftY: 1, rightX: 1 },
        { profile: GamepadProfile.RACING, speedIndex: 2 }
    );
    assert.equal(leftSteerRacing.throttle, ANALOG_MAX_VALUE);
    assert.equal(leftSteerRacing.steering, -ANALOG_MAX_VALUE);

    const leftOnlyRacing = mapGamepadState(
        { leftY: -1, leftX: 1, rightX: -1 },
        { profile: GamepadProfile.RACING, speedIndex: 2 }
    );
    assert.equal(leftOnlyRacing.throttle, 0);
    assert.equal(leftOnlyRacing.steering, ANALOG_MAX_VALUE);

    const ignoredRightX = mapGamepadState(
        { r2: 1, rightX: 1 },
        { profile: GamepadProfile.RACING, speedIndex: 2 }
    );
    assert.equal(ignoredRightX.throttle, ANALOG_MAX_VALUE);
    assert.equal(ignoredRightX.steering, 0);

    // DUAL_STICK: Sol çubuk X tamamen yok sayılır, yalnızca sağ çubuk X yön verir
    const dualIgnoredLeftX = mapGamepadState(
        { leftY: -1, leftX: -1, rightX: 0 },
        { profile: GamepadProfile.DUAL_STICK, speedIndex: 2 }
    );
    assert.equal(dualIgnoredLeftX.throttle, ANALOG_MAX_VALUE);
    assert.equal(dualIgnoredLeftX.steering, 0);

    // D-Pad yönleri analog çubuklara ve tetiklere öncelikli olmalı
    const dpadOverride = mapGamepadState(
        { dpadUp: true, dpadLeft: true, r2: 0, l2: 1, rightX: 1 },
        { profile: GamepadProfile.RACING, speedIndex: 2 }
    );
    assert.equal(dpadOverride.throttle, ANALOG_MAX_VALUE);
    assert.equal(dpadOverride.steering, -ANALOG_MAX_VALUE);
});

test('mapGamepadState enforces brake override, precision cap, speed presets, and turbo boost', () => {
    // Varsayılan %55 hız limiti
    const slow = mapGamepadState({ r2: 1, leftX: 1 }, { profile: GamepadProfile.RACING, speedIndex: 0 });
    assert.equal(slow.throttle, 33);
    assert.equal(slow.steering, 33);
    assert.equal(slow.effectiveSpeedPercent, 55);

    // × (Cross) ile %55 modunda bile geçici %100 turbo
    const turbo = mapGamepadState(
        { r2: 1, leftX: -1, cross: true },
        { profile: GamepadProfile.RACING, speedIndex: 0 }
    );
    assert.equal(turbo.turboActive, true);
    assert.equal(turbo.throttle, ANALOG_MAX_VALUE);
    assert.equal(turbo.steering, -ANALOG_MAX_VALUE);

    // □ (Square) ile %100 modunda %50 hassas manevra
    const precision = mapGamepadState(
        { r2: 1, leftX: 1, square: true },
        { profile: GamepadProfile.RACING, speedIndex: 2 }
    );
    assert.equal(precision.precisionActive, true);
    assert.equal(precision.throttle, 30);
    assert.equal(precision.steering, 30);

    // ○ (Circle) Acil fren tüm gaz ve dönüşleri sıfırlar
    const brake = mapGamepadState(
        { r2: 1, leftX: 1, cross: true, circle: true },
        { profile: GamepadProfile.RACING, speedIndex: 2 }
    );
    assert.equal(brake.braking, true);
    assert.equal(brake.active, true);
    assert.equal(brake.throttle, 0);
    assert.equal(brake.steering, 0);
});

test('processEdgeButtons handles L1/R1 speed clamping, Triangle mode toggle, and Options on rising edge only', () => {
    let cfg = { profile: GamepadProfile.RACING, speedIndex: 2 };
    let r = processEdgeButtons({ l1: true }, {}, cfg);
    assert.equal(r.configChanged, true);
    assert.equal(r.speedIndex, 1);

    // Basılı tutulurken tekrar tetiklenmemeli
    r = processEdgeButtons({ l1: true }, r.nextPrevButtons, { profile: r.profile, speedIndex: r.speedIndex });
    assert.equal(r.configChanged, false);
    assert.equal(r.speedIndex, 1);

    // Alt sınır 0'da kalmalı
    r = processEdgeButtons({ l1: true }, {}, { profile: r.profile, speedIndex: 0 });
    assert.equal(r.configChanged, false);
    assert.equal(r.speedIndex, 0);

    // R1 hızı artırır, Üçgen profili değiştirir, Options yardımı açar
    r = processEdgeButtons(
        { r1: true, triangle: true, options: true },
        {},
        { profile: GamepadProfile.RACING, speedIndex: 1 }
    );
    assert.equal(r.configChanged, true);
    assert.equal(r.speedIndex, 2);
    assert.equal(r.profile, GamepadProfile.DUAL_STICK);
    assert.equal(r.openHelp, true);
});

test('extractRawGamepadInput reads standard DualSense and ignores uncalibrated resting 0.0 trigger axes', () => {
    const standardPad = {
        mapping: 'standard',
        axes: [0.25, -0.5, -0.4, 0.1],
        buttons: Array.from({ length: 16 }, (_, idx) => {
            if (idx === 7) return { pressed: true, value: 0.85 };
            if (idx === 12) return { pressed: true, value: 1 };
            return { pressed: false, value: 0 };
        })
    };
    const stdRaw = extractRawGamepadInput(standardPad);
    assert.equal(stdRaw.leftX, 0.25);
    assert.equal(stdRaw.leftY, -0.5);
    assert.equal(stdRaw.rightX, -0.4);
    assert.equal(stdRaw.r2, 0.85);
    assert.equal(stdRaw.l2, 0);
    assert.equal(stdRaw.dpadUp, true);

    // Standart olmayan cihazda boşta 0.0 olan eksenler asla hayalet %50 gaz üretmemeli
    const bipolarState = {};
    const nonStdResting = {
        mapping: '',
        axes: [0, 0, 0, 0, 0, 0],
        buttons: Array.from({ length: 10 }, () => ({ pressed: false, value: 0 }))
    };
    const restingRaw = extractRawGamepadInput(nonStdResting, bipolarState);
    assert.equal(restingRaw.l2, 0);
    assert.equal(restingRaw.r2, 0);

    // -1 gözlemlendikten sonra gerçek iki kutuplu tetik (-1 -> 0, +1 -> 1) çalışmalı
    extractRawGamepadInput({ ...nonStdResting, axes: [0, 0, 0, -1, -1, 0] }, bipolarState);
    const activeBipolar = extractRawGamepadInput({ ...nonStdResting, axes: [0, 0, 0, -1, 0.5, 0] }, bipolarState);
    assert.equal(activeBipolar.l2, 0);
    assert.equal(activeBipolar.r2, 0.75);
});

test('speed-settings scales forward, reverse, turn, and digital pad masks accurately', () => {
    assert.equal(clampSpeedPercent(0), MIN_SPEED_PERCENT);
    assert.equal(clampSpeedPercent(200), MAX_SPEED_PERCENT);
    assert.equal(isFullPowerSettings(DEFAULT_SPEED_SETTINGS), true);
    assert.equal(formatSpeedPillLabel(DEFAULT_SPEED_SETTINGS), 'Hız');

    const precision = SPEED_TUNING_PRESETS[0];
    assert.equal(matchingSpeedPreset({ forward: 65, reverse: 55, turn: 40 }).id, 'precision');
    assert.equal(formatSpeedPillLabel({ forward: 80, reverse: 80, turn: 50 }), '80/50');
    assert.equal(formatSpeedPillLabel(precision), '65/55/40');

    const custom = normalizeSpeedSettings({ forward: 80, reverse: 50, turn: 40 });
    assert.deepEqual(applySpeedToAnalog(60, -60, custom), { throttle: 48, steering: -24 });
    assert.deepEqual(applySpeedToAnalog(-60, 60, custom), { throttle: -30, steering: 24 });
    assert.deepEqual(applySpeedToAnalog(0, 0, custom), { throttle: 0, steering: 0 });
    assert.deepEqual(
        applySpeedToMask(BIT_UP | BIT_LEFT, { forward: 70, reverse: 50, turn: 40 }),
        { throttle: 42, steering: -24 }
    );
    assert.deepEqual(
        applySpeedToMask(BIT_UP | BIT_DOWN, custom),
        { throttle: 0, steering: 0 }
    );
});

test('WebBleRobotClient.renameModule writes rename packet, forces disconnect even if connected=false, and transitions to DISCONNECTED', async () => {
    const stateHistory = [];
    const client = new WebBleRobotClient((state, deviceName, errorMessage) => {
        stateHistory.push({ state, deviceName, errorMessage });
    });

    const writtenPackets = [];
    let disconnectCalls = 0;
    let removedListeners = 0;

    client.state = ConnectionState.CONNECTED;
    client.device = {
        gatt: {
            connected: false,
            disconnect() {
                disconnectCalls++;
            }
        },
        removeEventListener() {
            removedListeners++;
        }
    };
    client.txChar = {
        properties: { writeWithoutResponse: true, write: true },
        async writeValueWithoutResponse(bytes) {
            writtenPackets.push(Array.from(bytes));
        }
    };

    const result = await client.renameModule('ROBO_9');
    assert.equal(result, 'ROBO_9');
    assert.deepEqual(writtenPackets, [Array.from(encodeRenamePacket('ROBO_9'))]);
    assert.equal(disconnectCalls, 2);
    assert.equal(removedListeners, 2);
    assert.equal(client.getState(), ConnectionState.DISCONNECTED);
    assert.deepEqual(stateHistory[stateHistory.length - 1], {
        state: ConnectionState.DISCONNECTED,
        deviceName: '',
        errorMessage: null
    });
});
