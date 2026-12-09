package com.robotkonsol.app.bluetooth;

import com.robotkonsol.app.protocol.RobotCommand;

/**
 * BLE ve Klasik Bluetooth istemcileri için ortak dijital/analog komut durumu tutucusu.
 */
final class RobotCommandState {

    private boolean analogMode = false;
    private int digitalMask = 0;
    private int throttle = 0;
    private int steering = 0;
    private boolean dirty = false;

    synchronized void prepareForConnect() {
        analogMode = false;
        digitalMask = 0;
        throttle = 0;
        steering = 0;
        dirty = true;
    }

    synchronized boolean setDigital(int rawMask) {
        int cleanMask = RobotCommand.sanitizeMask(rawMask);
        if (!analogMode && digitalMask == cleanMask) {
            return false;
        }
        analogMode = false;
        digitalMask = cleanMask;
        throttle = 0;
        steering = 0;
        dirty = true;
        notifyAll();
        return true;
    }

    synchronized boolean setAnalog(int rawThrottle, int rawSteering) {
        int cleanT = RobotCommand.clampAnalogAxis(rawThrottle);
        int cleanS = RobotCommand.clampAnalogAxis(rawSteering);
        if (analogMode && throttle == cleanT && steering == cleanS) {
            return false;
        }
        analogMode = true;
        throttle = cleanT;
        steering = cleanS;
        digitalMask = 0;
        dirty = true;
        notifyAll();
        return true;
    }

    synchronized void markDirty() {
        dirty = true;
        notifyAll();
    }

    synchronized void reset() {
        analogMode = false;
        digitalMask = 0;
        throttle = 0;
        steering = 0;
        dirty = false;
        notifyAll();
    }

    synchronized boolean isDirty() {
        return dirty;
    }

    synchronized boolean isStopState() {
        return (!analogMode && digitalMask == 0)
            || (analogMode && throttle == 0 && steering == 0);
    }

    synchronized byte[] consumeNextPacket() {
        dirty = false;
        return analogMode
            ? RobotCommand.encodeAnalogDualPacket(throttle, steering)
            : RobotCommand.encodeDualPacket(digitalMask);
    }
}
