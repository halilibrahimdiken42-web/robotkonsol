import { ConnectionState, WebBleRobotClient } from './ble-client.js?v=11';
import {
    GamepadProfile,
    PROFILE_LABELS,
    PhysicalGamepadManager,
    SPEED_LABELS,
    SPEED_PRESETS,
    clampSpeedIndex
} from './gamepad-controller.js?v=11';
import { createDualJoystickController } from './joystick-canvas.js?v=11';
import { createRobotPadController } from './pad-canvas.js?v=11';
import {
    describeActionTurkish,
    describeAnalogTurkish,
    sanitizeBluetoothName
} from './protocol.js?v=11';
import {
    DEFAULT_SPEED_SETTINGS,
    MAX_SPEED_PERCENT,
    MIN_SPEED_PERCENT,
    SPEED_STEP,
    SPEED_TUNING_PRESETS,
    applySpeedToAnalog,
    applySpeedToMask,
    formatSpeedPillLabel,
    isFullPowerSettings,
    matchingSpeedPreset,
    normalizeSpeedSettings
} from './speed-settings.js?v=11';

const STORAGE_MODE_KEY = 'robot_konsol_joystick_mode';
const STORAGE_GP_PROFILE_KEY = 'robot_konsol_gamepad_profile';
const STORAGE_GP_SPEED_KEY = 'robot_konsol_gamepad_speed';
const STORAGE_SPEED_SETTINGS_KEY = 'robot_konsol_speed_settings';

const unsupportedBanner = document.getElementById('unsupportedBanner');
const btnCopyUrl = document.getElementById('btnCopyUrl');
const statusDot = document.getElementById('statusDot');
const tvConnectionStatus = document.getElementById('tvConnectionStatus');
const btnRenameModule = document.getElementById('btnRenameModule');
const btnGamepad = document.getElementById('btnGamepad');
const gamepadDot = document.getElementById('gamepadDot');
const tvGamepadStatus = document.getElementById('tvGamepadStatus');
const btnSpeedSettings = document.getElementById('btnSpeedSettings');
const tvSpeedStatus = document.getElementById('tvSpeedStatus');
const btnModePad = document.getElementById('btnModePad');
const btnModeJoystick = document.getElementById('btnModeJoystick');
const tvActiveAction = document.getElementById('tvActiveAction');
const btnBluetooth = document.getElementById('btnBluetooth');
const btnBluetoothText = document.getElementById('btnBluetoothText');

const padCanvas = document.getElementById('padCanvas');
const joystickCanvas = document.getElementById('joystickCanvas');
const portraitTip = document.getElementById('portraitTip');
const btnDismissPortrait = document.getElementById('btnDismissPortrait');

const modalBackdrop = document.getElementById('modalBackdrop');
const modalTitle = document.getElementById('modalTitle');
const modalDesc = document.getElementById('modalDesc');
const modalInput = document.getElementById('modalInput');
const modalPreview = document.getElementById('modalPreview');
const modalCustomBody = document.getElementById('modalCustomBody');
const modalActions = document.getElementById('modalActions');
const toastEl = document.getElementById('toast');

let isJoystickMode = false;
let portraitDismissed = false;
let toastTimer = null;
let renameTimer = null;
let isGamepadModalOpen = false;
let lastMappedGamepad = null;
let lastConnState = ConnectionState.DISCONNECTED;
let lastConnDeviceName = '';

function loadDriveSpeedSettings() {
    try {
        const raw = localStorage.getItem(STORAGE_SPEED_SETTINGS_KEY);
        if (raw) {
            return normalizeSpeedSettings(JSON.parse(raw));
        }
    } catch {
    }
    return { ...DEFAULT_SPEED_SETTINGS };
}

let driveSpeedSettings = loadDriveSpeedSettings();

const client = new WebBleRobotClient((state, deviceName, errorMessage) => {
    updateConnectionUi(state, deviceName);
    if (errorMessage) {
        showToast(errorMessage);
    }
});

const padController = createRobotPadController(padCanvas, (mask) => {
    if (isJoystickMode) return;
    if (isFullPowerSettings(driveSpeedSettings)) {
        client.setCommandMask(mask);
        updateActionBadge(describeActionTurkish(mask), mask !== 0);
    } else if (mask === 0) {
        client.setAnalogCommand(0, 0);
        updateActionBadge('DUR', false);
    } else {
        const scaled = applySpeedToMask(mask, driveSpeedSettings);
        client.setAnalogCommand(scaled.throttle, scaled.steering);
        updateActionBadge(describeAnalogTurkish(scaled.throttle, scaled.steering), true);
    }
});

const joystickController = createDualJoystickController(joystickCanvas, (throttle, steering) => {
    if (!isJoystickMode) return;
    const scaled = applySpeedToAnalog(throttle, steering, driveSpeedSettings);
    client.setAnalogCommand(scaled.throttle, scaled.steering);
    updateActionBadge(
        describeAnalogTurkish(scaled.throttle, scaled.steering),
        scaled.throttle !== 0 || scaled.steering !== 0
    );
});

let savedGpProfile = GamepadProfile.RACING;
let savedGpSpeed = 2;
try {
    const rawProfile = localStorage.getItem(STORAGE_GP_PROFILE_KEY);
    if (rawProfile === GamepadProfile.DUAL_STICK) {
        savedGpProfile = GamepadProfile.DUAL_STICK;
    }
    const rawSpeed = localStorage.getItem(STORAGE_GP_SPEED_KEY);
    if (rawSpeed !== null) {
        savedGpSpeed = clampSpeedIndex(Number(rawSpeed));
    }
} catch {
}

const gamepadManager = new PhysicalGamepadManager({
    initialProfile: savedGpProfile,
    initialSpeedIndex: savedGpSpeed,
    onConnectionChange(info) {
        updateGamepadPill();
        syncGamepadHud(null);
        if (info.connected) {
            showToast(`${info.name} bağlandı (Options: Ayarlar)`);
        } else {
            showToast('PlayStation kolu bağlantısı kesildi.');
            resetAllControlInputs();
        }
        if (isGamepadModalOpen) {
            renderGamepadModalBody();
        }
    },
    onDriveChange(mapped, wasDriving) {
        if (mapped.active) {
            lastMappedGamepad = mapped;
            if (!wasDriving) {
                padController.reset();
                joystickController.reset();
            }
            if (!isJoystickMode) {
                applyControlMode(true, false, { preserveGamepad: true });
            }
            let outThrottle = mapped.throttle;
            let outSteering = mapped.steering;
            if (!mapped.braking && !mapped.turboActive) {
                const scaled = applySpeedToAnalog(outThrottle, outSteering, driveSpeedSettings);
                outThrottle = scaled.throttle;
                outSteering = scaled.steering;
            }
            client.setAnalogCommand(outThrottle, outSteering);
            const label = mapped.braking
                ? 'FREN'
                : describeAnalogTurkish(outThrottle, outSteering);
            updateActionBadge(label, mapped.braking || outThrottle !== 0 || outSteering !== 0);
            syncGamepadHud(mapped);
        } else if (wasDriving) {
            lastMappedGamepad = null;
            client.setAnalogCommand(0, 0);
            updateActionBadge('DUR', false);
            syncGamepadHud(null);
        }
    },
    onConfigAction(actionLabel, config) {
        persistGamepadConfig(config);
        updateGamepadPill();
        syncGamepadHud(lastMappedGamepad);
        if (actionLabel) {
            showToast(actionLabel);
        }
        if (isGamepadModalOpen) {
            renderGamepadModalBody();
        }
    },
    onToggleHelp() {
        if (isGamepadModalOpen) {
            closeModal();
        } else {
            openGamepadModal();
        }
    }
});

function persistGamepadConfig(config) {
    try {
        localStorage.setItem(STORAGE_GP_PROFILE_KEY, config.profile);
        localStorage.setItem(STORAGE_GP_SPEED_KEY, String(config.speedIndex));
    } catch {
    }
}

function updateGamepadPill() {
    const info = gamepadManager.getConnectedInfo();
    const cfg = gamepadManager.getConfig();
    if (info.connected) {
        btnGamepad.classList.remove('dimmed');
        btnGamepad.classList.add('connected');
        gamepadDot.classList.add('connected');
        const shortTag = info.name.startsWith('PS5')
            ? 'PS5'
            : (info.name.startsWith('PS4') ? 'PS4' : 'PS Kol');
        tvGamepadStatus.textContent = `${shortTag} %${cfg.speedPercent}`;
    } else {
        btnGamepad.classList.add('dimmed');
        btnGamepad.classList.remove('connected');
        gamepadDot.classList.remove('connected');
        tvGamepadStatus.textContent = 'PS Kol';
    }
}

function syncGamepadHud(mapped) {
    const info = gamepadManager.getConnectedInfo();
    if (!info.connected) {
        joystickController.setExternalState(null);
        return;
    }
    const cfg = gamepadManager.getConfig();
    const active = Boolean(mapped && mapped.active);
    joystickController.setExternalState({
        connected: true,
        active,
        visualThrottle: active ? mapped.visualThrottle : 0,
        visualSteering: active ? mapped.visualSteering : 0,
        braking: active ? mapped.braking : false,
        turboActive: active ? mapped.turboActive : false,
        precisionActive: active ? mapped.precisionActive : false,
        profileLabel: cfg.profileLabel,
        speedPercent: cfg.speedPercent,
        l2: active ? mapped.l2 : 0,
        r2: active ? mapped.r2 : 0
    });
}

function showToast(message) {
    toastEl.textContent = message;
    toastEl.classList.remove('hidden');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
        toastEl.classList.add('hidden');
    }, 3200);
}

function updateActionBadge(text, active) {
    tvActiveAction.textContent = text;
    tvActiveAction.classList.toggle('active', Boolean(active));
}

function resetAllControlInputs({ preserveGamepad = false } = {}) {
    padController.reset();
    joystickController.reset();
    if (!preserveGamepad) {
        lastMappedGamepad = null;
        gamepadManager.clearDriveState();
        syncGamepadHud(null);
    }
    client.setCommandMask(0);
    updateActionBadge('DUR', false);
}

function applyControlMode(joystickMode, persist, options = {}) {
    isJoystickMode = Boolean(joystickMode);
    resetAllControlInputs(options);

    padCanvas.classList.toggle('hidden', isJoystickMode);
    joystickCanvas.classList.toggle('hidden', !isJoystickMode);
    btnModePad.classList.toggle('active', !isJoystickMode);
    btnModeJoystick.classList.toggle('active', isJoystickMode);

    requestAnimationFrame(() => {
        if (isJoystickMode) joystickController.resize();
        else padController.resize();
    });

    if (persist) {
        try {
            localStorage.setItem(STORAGE_MODE_KEY, isJoystickMode ? '1' : '0');
        } catch {
        }
    }
}

function renderConnectionTexts() {
    const compact = window.innerWidth < 860;
    if (lastConnState === ConnectionState.CONNECTED) {
        tvConnectionStatus.textContent = compact
            ? (lastConnDeviceName || 'Robot')
            : `Bağlı: ${lastConnDeviceName}`;
        btnBluetoothText.textContent = compact ? 'Kes' : 'Bağlantıyı Kes';
    } else if (lastConnState === ConnectionState.CONNECTING) {
        tvConnectionStatus.textContent = compact
            ? (lastConnDeviceName || 'Bağlanıyor')
            : `Bağlanıyor: ${lastConnDeviceName}`;
        btnBluetoothText.textContent = compact ? 'Kes' : 'Bağlantıyı Kes';
    } else {
        tvConnectionStatus.textContent = compact ? 'Bağlı Değil' : 'Robot Bağlı Değil';
        btnBluetoothText.textContent = compact ? 'Bağlan' : 'Bluetooth Bağlan';
    }
}

function updateConnectionUi(state, deviceName) {
    lastConnState = state;
    lastConnDeviceName = deviceName || '';
    btnBluetooth.classList.remove('connecting', 'connected');

    if (state === ConnectionState.CONNECTED) {
        statusDot.style.background = 'var(--status-connected)';
        btnRenameModule.classList.remove('dimmed');
        btnBluetooth.classList.add('connected');
    } else if (state === ConnectionState.CONNECTING) {
        statusDot.style.background = 'var(--status-connecting)';
        btnRenameModule.classList.add('dimmed');
        btnBluetooth.classList.add('connecting');
    } else {
        statusDot.style.background = 'var(--status-disconnected)';
        btnRenameModule.classList.add('dimmed');
    }

    renderConnectionTexts();
}

function closeModal() {
    isGamepadModalOpen = false;
    modalBackdrop.classList.add('hidden');
    modalInput.classList.add('hidden');
    modalPreview.classList.add('hidden');
    modalCustomBody.classList.add('hidden');
    modalCustomBody.innerHTML = '';
    modalActions.innerHTML = '';
}

function openModal({ title, desc, showInput = false, initialInput = '', renderCustom = null, actions = [] }) {
    isGamepadModalOpen = false;
    modalTitle.textContent = title;
    modalDesc.textContent = desc;
    modalActions.innerHTML = '';
    modalCustomBody.innerHTML = '';

    if (showInput) {
        modalInput.classList.remove('hidden');
        modalInput.value = initialInput;
        modalPreview.classList.remove('hidden');
        updatePreview(initialInput);
    } else {
        modalInput.classList.add('hidden');
        modalPreview.classList.add('hidden');
    }

    if (typeof renderCustom === 'function') {
        modalCustomBody.classList.remove('hidden');
        renderCustom(modalCustomBody);
    } else {
        modalCustomBody.classList.add('hidden');
    }

    for (const act of actions) {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = act.primary ? 'btn-modal-primary' : 'btn-modal-secondary';
        if (act.danger) btn.classList.add('danger');
        btn.textContent = act.label;
        btn.addEventListener('click', act.onClick);
        modalActions.appendChild(btn);
    }

    modalBackdrop.classList.remove('hidden');
    if (showInput) {
        setTimeout(() => modalInput.focus(), 50);
    }
}

function renderGamepadModalBody() {
    const info = gamepadManager.getConnectedInfo();
    const cfg = gamepadManager.getConfig();
    modalDesc.textContent = info.connected
        ? `Bağlı kol: ${info.name} • Üçgen (△) ile sürüş modunu, L1/R1 ile hızı anında değiştirebilirsiniz.`
        : 'Kolunuzu Bluetooth (PS + Paylaş tuşlarına 3 sn basılı tutarak) veya USB-C kablo ile cihazınıza bağlayıp herhangi bir tuşa basın.';

    modalCustomBody.innerHTML = '';
    modalCustomBody.classList.remove('hidden');

    const profileSection = document.createElement('div');
    profileSection.className = 'gamepad-modal-section';
    const profileLabel = document.createElement('div');
    profileLabel.className = 'gamepad-section-label';
    profileLabel.textContent = 'Sürüş Modu (△ Tuşu)';
    const profileRow = document.createElement('div');
    profileRow.className = 'segment-row';

    for (const key of [GamepadProfile.RACING, GamepadProfile.DUAL_STICK]) {
        const chip = document.createElement('button');
        chip.type = 'button';
        chip.className = `segment-chip${cfg.profile === key ? ' active' : ''}`;
        chip.textContent = PROFILE_LABELS[key];
        chip.addEventListener('click', () => {
            gamepadManager.setProfile(key);
            renderGamepadModalBody();
        });
        profileRow.appendChild(chip);
    }
    profileSection.appendChild(profileLabel);
    profileSection.appendChild(profileRow);
    modalCustomBody.appendChild(profileSection);

    const speedSection = document.createElement('div');
    speedSection.className = 'gamepad-modal-section';
    const speedLabel = document.createElement('div');
    speedLabel.className = 'gamepad-section-label';
    speedLabel.textContent = 'Hız Limiti (L1 / R1)';
    const speedRow = document.createElement('div');
    speedRow.className = 'segment-row';

    SPEED_PRESETS.forEach((scale, idx) => {
        const chip = document.createElement('button');
        chip.type = 'button';
        chip.className = `segment-chip${cfg.speedIndex === idx ? ' active' : ''}`;
        chip.textContent = `%${Math.round(scale * 100)} ${SPEED_LABELS[idx]}`;
        chip.addEventListener('click', () => {
            gamepadManager.setSpeedIndex(idx);
            renderGamepadModalBody();
        });
        speedRow.appendChild(chip);
    });
    speedSection.appendChild(speedLabel);
    speedSection.appendChild(speedRow);
    modalCustomBody.appendChild(speedSection);

    const mapSection = document.createElement('div');
    mapSection.className = 'gamepad-modal-section';
    const mapLabel = document.createElement('div');
    mapLabel.className = 'gamepad-section-label';
    mapLabel.textContent = 'PlayStation Tuş Yerleşimi';
    const mapGrid = document.createElement('div');
    mapGrid.className = 'keymap-grid';

    const bindings = [
        ['R2 / L2', 'İleri / Geri gaz (oransal)'],
        ['Sol Çubuk', cfg.profile === GamepadProfile.RACING ? 'Sağa / Sola dönüş (önerilen)' : 'Sol Çubuk Gaz • Sağ Çubuk Yön'],
        ['○ Yuvarlak', 'Acil Fren (anında durdur)'],
        ['× Çarpı', 'Basılı tut: Geçici %100 Turbo'],
        ['□ Kare', 'Basılı tut: %50 Hassas manevra'],
        ['L1 / R1', 'Hız kademesini düşür / artır'],
        ['△ Üçgen', 'Yarış / Çift Çubuk modu değiştir'],
        ['D-Pad', 'Sabit tam güç yön tuşları']
    ];

    for (const [keyText, descText] of bindings) {
        const row = document.createElement('div');
        row.className = 'keymap-row';
        const badge = document.createElement('span');
        badge.className = 'key-badge';
        badge.textContent = keyText;
        const text = document.createElement('span');
        text.textContent = descText;
        row.appendChild(badge);
        row.appendChild(text);
        mapGrid.appendChild(row);
    }
    mapSection.appendChild(mapLabel);
    mapSection.appendChild(mapGrid);
    modalCustomBody.appendChild(mapSection);
}

function openGamepadModal() {
    openModal({
        title: 'PlayStation Kolu (DualSense / DualShock)',
        desc: '',
        renderCustom: () => renderGamepadModalBody(),
        actions: [{ label: 'Tamam', primary: true, onClick: closeModal }]
    });
    isGamepadModalOpen = true;
}

function updateSpeedPill() {
    const tuned = !isFullPowerSettings(driveSpeedSettings);
    tvSpeedStatus.textContent = formatSpeedPillLabel(driveSpeedSettings);
    btnSpeedSettings.classList.toggle('tuned', tuned);
}

function setDriveSpeedSettings(next, { reRenderModal = false } = {}) {
    driveSpeedSettings = normalizeSpeedSettings(next);
    try {
        localStorage.setItem(STORAGE_SPEED_SETTINGS_KEY, JSON.stringify(driveSpeedSettings));
    } catch {
    }
    updateSpeedPill();
    if (reRenderModal) {
        renderSpeedModalBody();
    }
}

function renderSpeedModalBody() {
    modalCustomBody.innerHTML = '';
    modalCustomBody.classList.remove('hidden');

    const presetSection = document.createElement('div');
    presetSection.className = 'gamepad-modal-section';
    const presetLabel = document.createElement('div');
    presetLabel.className = 'gamepad-section-label';
    presetLabel.textContent = 'Hazır Profiller';
    const presetRow = document.createElement('div');
    presetRow.className = 'segment-row';

    const activePreset = matchingSpeedPreset(driveSpeedSettings);
    for (const preset of SPEED_TUNING_PRESETS) {
        const chip = document.createElement('button');
        chip.type = 'button';
        chip.className = `segment-chip${activePreset && activePreset.id === preset.id ? ' active' : ''}`;
        chip.textContent = preset.label;
        chip.addEventListener('click', () => {
            setDriveSpeedSettings(
                { forward: preset.forward, reverse: preset.reverse, turn: preset.turn },
                { reRenderModal: true }
            );
        });
        presetRow.appendChild(chip);
    }

    presetSection.appendChild(presetLabel);
    presetSection.appendChild(presetRow);
    modalCustomBody.appendChild(presetSection);

    const axes = [
        { key: 'forward', label: 'İleri Hızı', helper: '' },
        { key: 'reverse', label: 'Geri Hızı', helper: '' },
        {
            key: 'turn',
            label: 'Sağ / Sol Dönüş (Manevra)',
            helper: 'Hem nokta dönüşlerini hem kavisli manevra sertliğini yumuşatır.'
        }
    ];

    for (const axis of axes) {
        const card = document.createElement('div');
        card.className = 'speed-slider-card';

        const header = document.createElement('div');
        header.className = 'speed-slider-header';
        const titleEl = document.createElement('span');
        titleEl.textContent = axis.label;
        const valueEl = document.createElement('span');
        valueEl.className = 'speed-value-badge';
        valueEl.textContent = `%${driveSpeedSettings[axis.key]}`;
        header.appendChild(titleEl);
        header.appendChild(valueEl);

        const range = document.createElement('input');
        range.type = 'range';
        range.className = 'speed-range';
        range.min = String(MIN_SPEED_PERCENT);
        range.max = String(MAX_SPEED_PERCENT);
        range.step = String(SPEED_STEP);
        range.value = String(driveSpeedSettings[axis.key]);

        range.addEventListener('input', () => {
            const val = Number(range.value);
            valueEl.textContent = `%${val}`;
            setDriveSpeedSettings({ ...driveSpeedSettings, [axis.key]: val });
            const matched = matchingSpeedPreset(driveSpeedSettings);
            Array.from(presetRow.children).forEach((chip, idx) => {
                const preset = SPEED_TUNING_PRESETS[idx];
                chip.classList.toggle('active', Boolean(matched && matched.id === preset.id));
            });
        });

        card.appendChild(header);
        card.appendChild(range);

        if (axis.helper) {
            const helperEl = document.createElement('p');
            helperEl.className = 'speed-helper';
            helperEl.textContent = axis.helper;
            card.appendChild(helperEl);
        }

        modalCustomBody.appendChild(card);
    }

    const noteEl = document.createElement('p');
    noteEl.className = 'speed-note';
    noteEl.textContent = 'Ayarlar Tuşlar, Joystick ve PS Kolu modlarında anında geçerlidir; Arduino kodunu yeniden yüklemeniz gerekmez.';
    modalCustomBody.appendChild(noteEl);
}

function openSpeedModal() {
    openModal({
        title: 'Hız & Manevra Ayarları',
        desc: 'Maç öncesinde rakip robota veya sahaya göre ileri, geri ve sağ/sol dönüş (manevra) hızlarını ayrı ayrı ayarlayın.',
        renderCustom: () => renderSpeedModalBody(),
        actions: [
            {
                label: 'Tam Güç',
                onClick: () => setDriveSpeedSettings(DEFAULT_SPEED_SETTINGS, { reRenderModal: true })
            },
            { label: 'Tamam', primary: true, onClick: closeModal }
        ]
    });
}

function updatePreview(raw) {
    const clean = sanitizeBluetoothName(raw);
    if (!clean) {
        modalPreview.textContent = 'Lütfen en az 1 geçerli karakter (harf veya rakam) girin.';
        modalPreview.classList.add('invalid');
    } else {
        modalPreview.textContent = `Modüle yazılacak ad: ${clean}`;
        modalPreview.classList.remove('invalid');
    }
}

modalInput.addEventListener('input', () => updatePreview(modalInput.value));

async function onBluetoothClicked() {
    resetAllControlInputs();

    if (!WebBleRobotClient.isSupported()) {
        openModal({
            title: 'Bluefy Tarayıcısı Gerekli',
            desc: 'iPhone Safari ve standart iOS tarayıcıları Bluetooth bağlantısını desteklemez. App Store\'dan ücretsiz "Bluefy – Web BLE Browser" uygulamasını indirip bu sayfanın linkini orada açın.',
            actions: [
                {
                    label: 'Linki Kopyala',
                    primary: true,
                    onClick: async () => {
                        await copyPageUrl();
                        closeModal();
                    }
                },
                { label: 'Kapat', onClick: closeModal }
            ]
        });
        return;
    }

    const state = client.getState();
    if (state === ConnectionState.CONNECTED || state === ConnectionState.CONNECTING) {
        const name = client.getConnectedDeviceName() || 'Robot';
        openModal({
            title: 'Bağlantı Kesilsin mi?',
            desc: `${name} robotuyla Bluetooth bağlantısı kesilecek ve robot durdurulacak.`,
            actions: [
                { label: 'Hayır', onClick: closeModal },
                {
                    label: 'Evet',
                    primary: true,
                    danger: true,
                    onClick: async () => {
                        closeModal();
                        resetAllControlInputs();
                        await client.disconnect();
                    }
                }
            ]
        });
        return;
    }

    await client.connect();
}

function onRenameClicked() {
    if (client.getState() !== ConnectionState.CONNECTED) {
        openModal({
            title: 'Önce Robota Bağlanın',
            desc: 'Bluetooth modülünün adını değiştirmek için önce robota bağlanmalısınız.',
            actions: [
                { label: 'Kapat', onClick: closeModal },
                {
                    label: 'Bluetooth Bağlan',
                    primary: true,
                    onClick: async () => {
                        closeModal();
                        await onBluetoothClicked();
                    }
                }
            ]
        });
        return;
    }

    resetAllControlInputs();
    const initial = sanitizeBluetoothName(client.getConnectedDeviceName());
    openModal({
        title: 'Bluetooth Modül Adını Değiştir',
        desc: 'Yarışma takım adınızı girin (en fazla 12 karakter, İngilizce harf, rakam, "-" veya "_"). Kaydedildiğinde robot kısa süreliğine yeniden başlatılır.',
        showInput: true,
        initialInput: initial,
        actions: [
            { label: 'Vazgeç', onClick: closeModal },
            {
                label: 'Adı Değiştir',
                primary: true,
                onClick: async () => {
                    const clean = sanitizeBluetoothName(modalInput.value);
                    if (!clean) {
                        showToast('Lütfen geçerli bir takım adı girin.');
                        return;
                    }
                    closeModal();
                    await performModuleRename(clean);
                }
            }
        ]
    });
}

async function performModuleRename(cleanName) {
    try {
        await client.renameModule(cleanName);
        clearTimeout(renameTimer);
        openModal({
            title: 'Modül Adı Güncelleniyor',
            desc: `Modüle '${cleanName}' adı gönderildi. Modül yeniden başlatılıyor (3 sn)...`,
            actions: []
        });

        renameTimer = setTimeout(() => {
            openModal({
                title: 'Yeniden Bağlanmaya Hazır',
                desc: `Modülünüz artık '${cleanName}' adıyla yayın yapıyor. Yeni adı görmek için yeniden bağlanın. Not: iPhone eski adı önbellekte tutabilir; listede hâlâ eski ad görünürse iPhone Ayarlar → Bluetooth'u kapatıp açın ve Bluefy'ı yeniden başlatın.`,
                actions: [
                    { label: 'Kapat', onClick: closeModal },
                    {
                        label: 'Yeni Adla Bağlan',
                        primary: true,
                        onClick: async () => {
                            closeModal();
                            await client.connect();
                        }
                    }
                ]
            });
        }, 3500);
    } catch (err) {
        showToast(err && err.message ? err.message : 'Modül adı değiştirilemedi.');
    }
}

async function copyPageUrl() {
    try {
        await navigator.clipboard.writeText(window.location.href);
        showToast('Sayfa linki kopyalandı.');
    } catch {
        showToast(window.location.href);
    }
}

function updateOrientationTip() {
    if (portraitDismissed) {
        portraitTip.classList.add('hidden');
        return;
    }
    const isPortrait = window.innerHeight > window.innerWidth * 1.05;
    portraitTip.classList.toggle('hidden', !isPortrait);
}

btnModePad.addEventListener('click', () => applyControlMode(false, true));
btnModeJoystick.addEventListener('click', () => applyControlMode(true, true));
btnBluetooth.addEventListener('click', onBluetoothClicked);
btnRenameModule.addEventListener('click', onRenameClicked);
btnGamepad.addEventListener('click', openGamepadModal);
btnSpeedSettings.addEventListener('click', () => {
    resetAllControlInputs();
    openSpeedModal();
});
modalBackdrop.addEventListener('click', (e) => {
    if (e.target === modalBackdrop) {
        closeModal();
    }
});
btnCopyUrl.addEventListener('click', copyPageUrl);
btnDismissPortrait.addEventListener('click', () => {
    portraitDismissed = true;
    portraitTip.classList.add('hidden');
});

window.addEventListener('resize', () => {
    updateOrientationTip();
    renderConnectionTexts();
});
window.addEventListener('orientationchange', () => {
    setTimeout(() => {
        updateOrientationTip();
        renderConnectionTexts();
        if (isJoystickMode) joystickController.resize();
        else padController.resize();
    }, 150);
});

window.addEventListener('blur', resetAllControlInputs);
window.addEventListener('pagehide', resetAllControlInputs);
document.addEventListener('visibilitychange', () => {
    if (document.hidden) {
        resetAllControlInputs();
    }
});

if (!WebBleRobotClient.isSupported()) {
    unsupportedBanner.classList.remove('hidden');
}

let savedJoystick = false;
try {
    savedJoystick = localStorage.getItem(STORAGE_MODE_KEY) === '1';
} catch {
}
applyControlMode(savedJoystick, false);
updateConnectionUi(ConnectionState.DISCONNECTED, '');
updateGamepadPill();
updateSpeedPill();
updateOrientationTip();
gamepadManager.start();
