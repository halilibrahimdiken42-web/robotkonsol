import {
    OPTIONAL_BLE_SERVICES,
    selectWritableCharacteristic
} from './control-logic.js';
import {
    clampAnalogAxis,
    encodeAnalogDualPacket,
    encodeDualPacket,
    encodeRenamePacket,
    sanitizeBluetoothName,
    sanitizeMask
} from './protocol.js';

export const ConnectionState = Object.freeze({
    DISCONNECTED: 'DISCONNECTED',
    CONNECTING: 'CONNECTING',
    CONNECTED: 'CONNECTED'
});

const HEARTBEAT_INTERVAL_MS = 100;
const MIN_WRITE_INTERVAL_MS = 50;
const STOP_MIN_INTERVAL_MS = 15;
const RECONNECT_ATTEMPT_TIMEOUT_MS = 3500;
const AUTO_RECONNECT_DELAYS_MS = [250, 450, 650, 850, 1100, 1400, 1800, 2200];

export class WebBleRobotClient {
    constructor(onStateChange) {
        this.onStateChange = onStateChange;
        this.state = ConnectionState.DISCONNECTED;
        this.deviceName = '';
        this.device = null;
        this.txChar = null;
        this.preferNoResponse = true;
        this.noResponseFailures = 0;

        this.generation = 0;
        this.writerRunning = false;
        this.wakeResolver = null;
        this.inFlightPromise = Promise.resolve();
        this.lastWriteTime = 0;
        this.stopRepeatPending = 0;
        this.wasConnected = false;
        this.userDisconnect = false;
        this.reconnecting = false;

        this.analogMode = false;
        this.digitalMask = 0;
        this.throttle = 0;
        this.steering = 0;
        this.dirty = false;

        this._boundDisconnected = () => this._handleUnexpectedDisconnect();
    }

    static isSupported() {
        return typeof navigator !== 'undefined'
            && Boolean(navigator.bluetooth && typeof navigator.bluetooth.requestDevice === 'function');
    }

    getState() {
        return this.state;
    }

    getConnectedDeviceName() {
        return this.deviceName;
    }

    async connect() {
        if (!WebBleRobotClient.isSupported()) {
            this._notify(ConnectionState.DISCONNECTED, '', 'Bu tarayıcı Web Bluetooth desteklemiyor.');
            return false;
        }

        let selectedDevice;
        try {
            // Kullanıcı etkileşimi kaybolmadan doğrudan requestDevice çağrılır
            selectedDevice = await navigator.bluetooth.requestDevice({
                acceptAllDevices: true,
                optionalServices: OPTIONAL_BLE_SERVICES
            });
        } catch (err) {
            if (err && (err.name === 'NotFoundError' || err.name === 'AbortError')) {
                return false;
            }
            this._notify(
                ConnectionState.DISCONNECTED,
                '',
                'Bluetooth taraması başlatılamadı. İzinleri ve Bluetooth ayarını kontrol edin.'
            );
            return false;
        }

        const connGen = ++this.generation;
        this.userDisconnect = false;
        this.wasConnected = false;
        this.reconnecting = false;
        await this._teardownSession(false);

        const resolvedName = (selectedDevice.name && selectedDevice.name.trim())
            ? selectedDevice.name.trim()
            : 'BLE Robot';

        this.device = selectedDevice;
        this.device.addEventListener('gattserverdisconnected', this._boundDisconnected);
        this.analogMode = false;
        this.digitalMask = 0;
        this.throttle = 0;
        this.steering = 0;
        this.lastWriteTime = 0;
        this.stopRepeatPending = 0;
        this.dirty = true;
        this._notify(ConnectionState.CONNECTING, resolvedName, null);

        try {
            const server = await selectedDevice.gatt.connect();
            if (connGen !== this.generation) {
                this._disconnectDeviceQuietly(selectedDevice);
                return false;
            }

            const txEntry = await this._discoverTxCharacteristic(server);
            if (connGen !== this.generation) {
                this._disconnectDeviceQuietly(selectedDevice);
                return false;
            }

            if (!txEntry) {
                this._disconnectDeviceQuietly(selectedDevice);
                this.device = null;
                this._notify(
                    ConnectionState.DISCONNECTED,
                    '',
                    'Bu cihazda HM-10 / BT05 seri portu (FFE1) bulunamadı.'
                );
                return false;
            }

            this.txChar = txEntry.characteristic;
            const props = txEntry.characteristic.properties || {};
            this.preferNoResponse = Boolean(props.writeWithoutResponse);
            this.noResponseFailures = 0;
            this.wasConnected = true;

            this._startWriterLoop(connGen);
            this._notify(ConnectionState.CONNECTED, resolvedName, null);
            return true;
        } catch (err) {
            if (connGen === this.generation) {
                this._disconnectDeviceQuietly(selectedDevice);
                this.device = null;
                this.txChar = null;
                this._notify(
                    ConnectionState.DISCONNECTED,
                    '',
                    'Robota bağlanılamadı. Modülün açık ve yakında olduğundan emin olun.'
                );
            }
            return false;
        }
    }

    _isStopState() {
        return (!this.analogMode && this.digitalMask === 0)
            || (this.analogMode && this.throttle === 0 && this.steering === 0);
    }

    setCommandMask(rawMask) {
        const clean = sanitizeMask(rawMask);
        if (!this.analogMode && this.digitalMask === clean) {
            return;
        }
        const wasStop = this._isStopState();
        this.analogMode = false;
        this.digitalMask = clean;
        this.throttle = 0;
        this.steering = 0;
        const nowStop = this._isStopState();
        if (!wasStop && nowStop) {
            this.stopRepeatPending = 1;
        } else if (!nowStop) {
            this.stopRepeatPending = 0;
        }
        this.dirty = true;
        this._wakeWriter();
    }

    setAnalogCommand(rawThrottle, rawSteering) {
        const cleanT = clampAnalogAxis(rawThrottle);
        const cleanS = clampAnalogAxis(rawSteering);
        if (this.analogMode && this.throttle === cleanT && this.steering === cleanS) {
            return;
        }
        const wasStop = this._isStopState();
        this.analogMode = true;
        this.throttle = cleanT;
        this.steering = cleanS;
        this.digitalMask = 0;
        const nowStop = this._isStopState();
        if (!wasStop && nowStop) {
            this.stopRepeatPending = 1;
        } else if (!nowStop) {
            this.stopRepeatPending = 0;
        }
        this.dirty = true;
        this._wakeWriter();
    }

    async renameModule(rawName) {
        const cleanName = sanitizeBluetoothName(rawName);
        if (!cleanName) {
            throw new Error('Geçerli bir takım adı girin.');
        }
        if (this.state !== ConnectionState.CONNECTED || !this.device || !this.txChar) {
            throw new Error('Ad değiştirmek için önce robota bağlanın.');
        }

        const ch = this.txChar;
        const dev = this.device;

        this.generation++;
        this.userDisconnect = true;
        this.wasConnected = false;
        this.reconnecting = false;
        this.writerRunning = false;
        this._wakeWriter();
        this.txChar = null;
        this.device = null;
        this.analogMode = false;
        this.digitalMask = 0;
        this.throttle = 0;
        this.steering = 0;
        this.dirty = false;

        try {
            await this.inFlightPromise;
        } catch {
        }
        await delay(60);

        const packet = encodeRenamePacket(cleanName);
        let sent = false;
        for (let attempt = 0; attempt < 3 && !sent; attempt++) {
            if (attempt > 0) {
                await delay(50);
            }
            sent = await this._writeBytes(ch, packet);
        }

        if (sent) {
            await delay(220);
        }
        this._disconnectDeviceQuietly(dev);
        await delay(150);
        this._disconnectDeviceQuietly(dev);
        this._notify(ConnectionState.DISCONNECTED, '', null);

        if (!sent) {
            throw new Error('İsim değiştirme paketi modüle gönderilemedi.');
        }
        return cleanName;
    }

    async disconnect() {
        this.generation++;
        this.userDisconnect = true;
        this.wasConnected = false;
        this.reconnecting = false;
        await this._teardownSession(true);
        this._notify(ConnectionState.DISCONNECTED, '', null);
    }

    async _discoverTxCharacteristic(server) {
        let services = [];
        try {
            services = await server.getPrimaryServices();
        } catch {
            services = [];
        }

        if (!services || services.length === 0) {
            const probed = [];
            for (const uuid of OPTIONAL_BLE_SERVICES) {
                try {
                    const svc = await server.getPrimaryService(uuid);
                    if (svc) probed.push(svc);
                } catch {
                }
            }
            services = probed;
        }

        const candidates = [];
        for (const service of services) {
            let chars = [];
            try {
                chars = await service.getCharacteristics();
            } catch {
                continue;
            }
            for (const ch of chars) {
                candidates.push({
                    serviceUuid: service.uuid,
                    characteristicUuid: ch.uuid,
                    properties: ch.properties || {},
                    characteristic: ch
                });
            }
        }

        return selectWritableCharacteristic(candidates);
    }

    _startWriterLoop(connGen) {
        this.writerRunning = true;
        const loop = async () => {
            while (this.writerRunning && connGen === this.generation && this.txChar) {
                if (!this.dirty) {
                    await this._waitForWakeOrTimeout(HEARTBEAT_INTERVAL_MS);
                }
                if (!this.writerRunning || connGen !== this.generation || !this.txChar) {
                    break;
                }

                // HM-10 (9600 baud) UART tampon taşmasını önlemek için paket aralığı sınırı
                const isStop = this._isStopState();
                const minGap = isStop ? STOP_MIN_INTERVAL_MS : MIN_WRITE_INTERVAL_MS;
                const elapsed = Date.now() - this.lastWriteTime;
                if (elapsed < minGap) {
                    await this._waitForWakeOrTimeout(minGap - elapsed);
                    continue;
                }

                this.dirty = false;
                const packet = this.analogMode
                    ? encodeAnalogDualPacket(this.throttle, this.steering)
                    : encodeDualPacket(this.digitalMask);

                this.inFlightPromise = this._writeBytes(this.txChar, packet);
                const ok = await this.inFlightPromise;
                this.lastWriteTime = Date.now();
                if (ok && this._isStopState() && this.stopRepeatPending > 0 && !this.dirty) {
                    this.stopRepeatPending--;
                    this.dirty = true;
                } else if (!ok && this.writerRunning && connGen === this.generation) {
                    await delay(30);
                }
            }
        };
        loop();
    }

    async _writeBytes(characteristic, bytes) {
        if (!characteristic) return false;
        const props = characteristic.properties || {};

        if (this.preferNoResponse && typeof characteristic.writeValueWithoutResponse === 'function') {
            try {
                await characteristic.writeValueWithoutResponse(bytes);
                this.noResponseFailures = 0;
                return true;
            } catch (err) {
                this.noResponseFailures++;
                if (props.write && this.noResponseFailures >= 3) {
                    this.preferNoResponse = false;
                } else {
                    return false;
                }
            }
        }

        if (typeof characteristic.writeValueWithResponse === 'function') {
            try {
                await characteristic.writeValueWithResponse(bytes);
                return true;
            } catch {
                return false;
            }
        }

        if (typeof characteristic.writeValue === 'function') {
            try {
                await characteristic.writeValue(bytes);
                return true;
            } catch {
                return false;
            }
        }

        return false;
    }

    _handleUnexpectedDisconnect() {
        if (this.state === ConnectionState.DISCONNECTED || this.reconnecting) {
            return;
        }
        if (this.userDisconnect || !this.wasConnected || !this.device) {
            this.generation++;
            this.writerRunning = false;
            this._wakeWriter();
            this.txChar = null;
            this.device = null;
            this._notify(ConnectionState.DISCONNECTED, '', 'Robot ile Bluetooth bağlantısı koptu.');
            return;
        }

        const retryDevice = this.device;
        const retryName = this.deviceName || 'BLE Robot';
        const connGen = ++this.generation;
        this.reconnecting = true;
        this.writerRunning = false;
        this._wakeWriter();
        this.txChar = null;
        this._notify(ConnectionState.CONNECTING, retryName, null);
        this._attemptAutoReconnect(connGen, retryDevice, retryName);
    }

    async _attemptAutoReconnect(connGen, retryDevice, retryName) {
        for (const waitMs of AUTO_RECONNECT_DELAYS_MS) {
            await delay(waitMs);
            if (connGen !== this.generation || this.userDisconnect) {
                this.reconnecting = false;
                return;
            }
            try {
                const server = await withTimeout(retryDevice.gatt.connect(), RECONNECT_ATTEMPT_TIMEOUT_MS);
                if (connGen !== this.generation || this.userDisconnect) {
                    this.reconnecting = false;
                    this._disconnectDeviceQuietly(retryDevice);
                    return;
                }
                const txEntry = await withTimeout(this._discoverTxCharacteristic(server), RECONNECT_ATTEMPT_TIMEOUT_MS);
                if (connGen !== this.generation || this.userDisconnect) {
                    this.reconnecting = false;
                    this._disconnectDeviceQuietly(retryDevice);
                    return;
                }
                if (!txEntry) {
                    try {
                        if (retryDevice.gatt && retryDevice.gatt.connected) {
                            retryDevice.gatt.disconnect();
                        }
                    } catch {
                    }
                    continue;
                }

                this.device = retryDevice;
                this.txChar = txEntry.characteristic;
                const props = txEntry.characteristic.properties || {};
                this.preferNoResponse = Boolean(props.writeWithoutResponse);
                this.noResponseFailures = 0;
                this.analogMode = false;
                this.digitalMask = 0;
                this.throttle = 0;
                this.steering = 0;
                this.lastWriteTime = 0;
                this.stopRepeatPending = 0;
                this.dirty = true;
                this.wasConnected = true;
                this.reconnecting = false;

                this._startWriterLoop(connGen);
                this._notify(ConnectionState.CONNECTED, retryName, null);
                return;
            } catch {
                try {
                    if (retryDevice.gatt && retryDevice.gatt.connected) {
                        retryDevice.gatt.disconnect();
                    }
                } catch {
                }
            }
        }

        if (connGen === this.generation && !this.userDisconnect) {
            this.reconnecting = false;
            this.wasConnected = false;
            this.txChar = null;
            this.device = null;
            this._disconnectDeviceQuietly(retryDevice);
            this._notify(ConnectionState.DISCONNECTED, '', 'Robot ile Bluetooth bağlantısı koptu.');
        }
    }

    async _teardownSession(sendStopPacket) {
        this.writerRunning = false;
        this._wakeWriter();

        const dev = this.device;
        const ch = this.txChar;
        this.device = null;
        this.txChar = null;

        try {
            await this.inFlightPromise;
        } catch {
        }

        if (sendStopPacket && ch && dev && dev.gatt && dev.gatt.connected) {
            await this._writeBytes(ch, encodeDualPacket(0));
            await delay(40);
        }

        this._disconnectDeviceQuietly(dev);
    }

    _disconnectDeviceQuietly(dev) {
        if (!dev) return;
        try {
            dev.removeEventListener('gattserverdisconnected', this._boundDisconnected);
        } catch {
        }
        try {
            if (dev.gatt && typeof dev.gatt.disconnect === 'function') {
                dev.gatt.disconnect();
            }
        } catch {
        }
    }

    _waitForWakeOrTimeout(ms) {
        return new Promise((resolve) => {
            const timer = setTimeout(() => {
                if (this.wakeResolver === finish) {
                    this.wakeResolver = null;
                }
                resolve();
            }, ms);
            const finish = () => {
                clearTimeout(timer);
                resolve();
            };
            this.wakeResolver = finish;
        });
    }

    _wakeWriter() {
        if (this.wakeResolver) {
            const fn = this.wakeResolver;
            this.wakeResolver = null;
            fn();
        }
    }

    _notify(state, deviceName, errorMessage) {
        this.state = state;
        this.deviceName = deviceName || '';
        if (this.onStateChange) {
            this.onStateChange(state, this.deviceName, errorMessage || null);
        }
    }
}

function delay(ms) {
    return new Promise((resolve) => setTimeout(resolve, ms));
}

function withTimeout(promise, timeoutMs) {
    return new Promise((resolve, reject) => {
        const timer = setTimeout(() => reject(new Error('timeout')), timeoutMs);
        Promise.resolve(promise).then(
            (val) => {
                clearTimeout(timer);
                resolve(val);
            },
            (err) => {
                clearTimeout(timer);
                reject(err);
            }
        );
    });
}
