import { DualJoystickTracker } from './control-logic.js';
import { attachTouchCanvas, drawRoundedRect, triggerHapticTick } from './canvas-utils.js';

const COLOR_WELL_BG = '#111C33';
const COLOR_WELL_BORDER = '#243452';
const COLOR_SLOT_BG = '#0A101E';
const COLOR_KNOB_BODY = '#334155';
const COLOR_KNOB_BODY_ACTIVE = '#475569';
const COLOR_KNOB_CAP = '#1E293B';
const COLOR_KNOB_INNER_RING = '#64748B';
const COLOR_FORWARD = '#10B981';
const COLOR_REVERSE = '#F97316';
const COLOR_STEER = '#3B82F6';
const COLOR_LABEL_IDLE = '#94A3B8';
const COLOR_BRAKE = '#EF4444';
const COLOR_TURBO = '#F59E0B';

export function createDualJoystickController(canvas, onAnalogChange) {
    const tracker = new DualJoystickTracker();
    let leftCx = 0;
    let leftCy = 0;
    let rightCx = 0;
    let rightCy = 0;
    let wellRadius = 0;
    let knobRadius = 0;
    let maxTravel = 0;

    let lastThrottle = 0;
    let lastSteering = 0;
    let externalState = null;
    let lastExtSignature = '';

    function layout(w, h) {
        const halfW = w / 2;
        const labelBand = Math.max(36, h * 0.135);
        const maxByHeight = (h - 2 * labelBand) * 0.5;
        const maxByWidth = (halfW - 28) * 0.43;

        wellRadius = Math.max(42, Math.min(maxByHeight, maxByWidth));
        knobRadius = wellRadius * 0.39;
        maxTravel = wellRadius - knobRadius - 6;

        leftCx = halfW * 0.5;
        leftCy = h * 0.5;
        rightCx = halfW + halfW * 0.5;
        rightCy = h * 0.5;

        tracker.setGeometry(leftCx, leftCy, rightCx, rightCy, maxTravel, halfW);
    }

    function emitIfChanged() {
        if (tracker.throttle !== lastThrottle || tracker.steering !== lastSteering) {
            lastThrottle = tracker.throttle;
            lastSteering = tracker.steering;
            if (onAnalogChange) onAnalogChange(tracker.throttle, tracker.steering);
        }
    }

    function drawWell(ctx, cx, cy, activeColor, normAbs, engaged) {
        ctx.beginPath();
        ctx.arc(cx, cy, wellRadius, 0, Math.PI * 2);
        ctx.fillStyle = COLOR_WELL_BG;
        ctx.fill();

        ctx.lineWidth = 4;
        ctx.strokeStyle = engaged ? '#334155' : COLOR_WELL_BORDER;
        ctx.stroke();

        ctx.beginPath();
        ctx.arc(cx, cy, knobRadius * 0.55, 0, Math.PI * 2);
        ctx.lineWidth = 1.5;
        ctx.strokeStyle = '#1E293B';
        ctx.stroke();

        if (activeColor && normAbs > 0.05) {
            ctx.beginPath();
            ctx.arc(cx, cy, wellRadius, 0, Math.PI * 2);
            ctx.lineWidth = 4.5;
            ctx.strokeStyle = activeColor;
            ctx.globalAlpha = Math.min(1, 0.35 + 0.65 * normAbs);
            ctx.stroke();
            ctx.globalAlpha = 1;
        }
    }

    function drawThumbcap(ctx, cx, cy, active, glowColor) {
        ctx.beginPath();
        ctx.arc(cx, cy + 5, knobRadius, 0, Math.PI * 2);
        ctx.fillStyle = 'rgba(0, 0, 0, 0.47)';
        ctx.fill();

        ctx.beginPath();
        ctx.arc(cx, cy, knobRadius, 0, Math.PI * 2);
        ctx.fillStyle = active ? COLOR_KNOB_BODY_ACTIVE : COLOR_KNOB_BODY;
        ctx.fill();

        ctx.beginPath();
        ctx.arc(cx, cy, knobRadius * 0.78, 0, Math.PI * 2);
        ctx.fillStyle = COLOR_KNOB_CAP;
        ctx.fill();

        ctx.beginPath();
        ctx.arc(cx, cy, knobRadius * 0.50, 0, Math.PI * 2);
        ctx.lineWidth = 2;
        ctx.strokeStyle = COLOR_KNOB_INNER_RING;
        ctx.stroke();

        ctx.beginPath();
        ctx.arc(cx, cy, knobRadius, 0, Math.PI * 2);
        ctx.lineWidth = 3;
        ctx.strokeStyle = glowColor || '#475569';
        ctx.stroke();
    }

    function drawVerticalGuideLabel(ctx, cx, baselineY, pointingUp, label, active, activeColor, labelSize) {
        const color = active ? activeColor : COLOR_LABEL_IDLE;
        ctx.font = `700 ${labelSize}px system-ui, -apple-system, sans-serif`;
        ctx.textAlign = 'center';
        ctx.textBaseline = 'alphabetic';

        const textW = ctx.measureText(label).width;
        const arrowSize = 10;
        const arrowCx = cx - textW * 0.5 - arrowSize - 4;
        const arrowCy = baselineY - labelSize * 0.36;

        ctx.fillStyle = color;
        ctx.beginPath();
        if (pointingUp) {
            ctx.moveTo(arrowCx, arrowCy - arrowSize * 0.55);
            ctx.lineTo(arrowCx + arrowSize * 0.6, arrowCy + arrowSize * 0.45);
            ctx.lineTo(arrowCx - arrowSize * 0.6, arrowCy + arrowSize * 0.45);
        } else {
            ctx.moveTo(arrowCx, arrowCy + arrowSize * 0.55);
            ctx.lineTo(arrowCx + arrowSize * 0.6, arrowCy - arrowSize * 0.45);
            ctx.lineTo(arrowCx - arrowSize * 0.6, arrowCy - arrowSize * 0.45);
        }
        ctx.closePath();
        ctx.fill();
        ctx.fillText(label, cx + arrowSize * 0.4, baselineY);
    }

    function drawHorizontalGuideLabel(ctx, cx, baselineY, pointingLeft, label, active, labelSize) {
        const color = active ? COLOR_STEER : COLOR_LABEL_IDLE;
        ctx.font = `700 ${labelSize}px system-ui, -apple-system, sans-serif`;
        ctx.textAlign = 'center';
        ctx.textBaseline = 'alphabetic';

        const textW = ctx.measureText(label).width;
        const arrowSize = 10;
        const arrowCy = baselineY - labelSize * 0.36;
        const arrowCx = pointingLeft
            ? cx - textW * 0.5 - arrowSize - 4
            : cx + textW * 0.5 + arrowSize + 4;

        ctx.fillStyle = color;
        ctx.beginPath();
        if (pointingLeft) {
            ctx.moveTo(arrowCx - arrowSize * 0.55, arrowCy);
            ctx.lineTo(arrowCx + arrowSize * 0.45, arrowCy - arrowSize * 0.6);
            ctx.lineTo(arrowCx + arrowSize * 0.45, arrowCy + arrowSize * 0.6);
        } else {
            ctx.moveTo(arrowCx + arrowSize * 0.55, arrowCy);
            ctx.lineTo(arrowCx - arrowSize * 0.45, arrowCy - arrowSize * 0.6);
            ctx.lineTo(arrowCx - arrowSize * 0.45, arrowCy + arrowSize * 0.6);
        }
        ctx.closePath();
        ctx.fill();
        ctx.fillText(label, cx, baselineY);
    }

    function drawGamepadHud(ctx, w, h) {
        if (!externalState || !externalState.connected) return;

        const barW = w < 640 ? 34 : 44;
        const barH = 7;
        const pillH = 26;
        const pillY = h - pillH - 8;
        const l2 = Math.max(0, Math.min(1, Number(externalState.l2) || 0));
        const r2 = Math.max(0, Math.min(1, Number(externalState.r2) || 0));

        let badgeText = `%${externalState.speedPercent || 100}`;
        let badgeColor = '#94A3B8';
        if (externalState.braking) {
            badgeText = 'FREN';
            badgeColor = COLOR_BRAKE;
        } else if (externalState.turboActive) {
            badgeText = 'TURBO %100';
            badgeColor = COLOR_TURBO;
        } else if (externalState.precisionActive) {
            badgeText = 'HASSAS %50';
            badgeColor = COLOR_STEER;
        } else {
            badgeText = `Hız %${externalState.speedPercent || 100}`;
        }

        const profileShort = externalState.profileLabel || 'Yarış (R2/L2)';
        const labelText = `PS: ${profileShort} • ${badgeText}`;
        const fontSize = w < 640 ? 10.5 : 11.5;
        ctx.font = `700 ${fontSize}px system-ui, -apple-system, sans-serif`;
        const textW = ctx.measureText(labelText).width;
        const totalW = Math.min(w - 20, textW + barW * 2 + 66);
        const pillX = (w - totalW) * 0.5;

        ctx.fillStyle = 'rgba(15, 23, 42, 0.90)';
        drawRoundedRect(ctx, pillX, pillY, totalW, pillH, 13);
        ctx.fill();

        ctx.lineWidth = 1;
        ctx.strokeStyle = externalState.braking ? COLOR_BRAKE : '#26354D';
        ctx.stroke();

        // Sol tetik mini bar (L2)
        const l2X = pillX + 10;
        const barY = pillY + (pillH - barH) * 0.5;
        ctx.fillStyle = '#0A101E';
        drawRoundedRect(ctx, l2X, barY, barW, barH, 3.5);
        ctx.fill();
        if (l2 > 0.03) {
            ctx.fillStyle = COLOR_REVERSE;
            drawRoundedRect(ctx, l2X, barY, Math.max(4, barW * l2), barH, 3.5);
            ctx.fill();
        }

        // Orta durum yazısı
        ctx.fillStyle = badgeColor === '#94A3B8' ? '#E2E8F0' : badgeColor;
        ctx.textAlign = 'center';
        ctx.textBaseline = 'middle';
        ctx.fillText(labelText, w * 0.5, pillY + pillH * 0.5 + 0.5);

        // Sağ tetik mini bar (R2)
        const r2X = pillX + totalW - barW - 10;
        ctx.fillStyle = '#0A101E';
        drawRoundedRect(ctx, r2X, barY, barW, barH, 3.5);
        ctx.fill();
        if (r2 > 0.03) {
            ctx.fillStyle = COLOR_FORWARD;
            drawRoundedRect(ctx, r2X, barY, Math.max(4, barW * r2), barH, 3.5);
            ctx.fill();
        }
    }

    function draw(ctx, w, h) {
        ctx.clearRect(0, 0, w, h);
        if (wellRadius <= 0) return;

        const labelSize = Math.max(13, Math.min(19, wellRadius * 0.14));
        const extActive = Boolean(externalState && externalState.active);
        const braking = Boolean(extActive && externalState.braking);

        // Sol Çubuk: Gaz (İleri / Geri)
        const leftNorm = extActive ? (externalState.visualThrottle || 0) : tracker.leftVisualNorm;
        const leftDir = extActive
            ? (leftNorm > 0.01 ? 1 : (leftNorm < -0.01 ? -1 : 0))
            : (tracker.throttle > 0 ? 1 : (tracker.throttle < 0 ? -1 : 0));
        const leftActiveColor = braking
            ? COLOR_BRAKE
            : leftDir > 0
                ? COLOR_FORWARD
                : (leftDir < 0 ? COLOR_REVERSE : null);
        const leftEngaged = extActive
            ? (braking || Math.abs(leftNorm) > 0.01)
            : tracker.isLeftActive();
        const leftGlowAmount = braking ? Math.max(Math.abs(leftNorm), 0.75) : Math.abs(leftNorm);

        drawWell(ctx, leftCx, leftCy, leftActiveColor, leftGlowAmount, leftEngaged);

        const vSlotHalfW = knobRadius * 0.42;
        const vSlotHalfH = maxTravel + knobRadius * 0.35;
        ctx.fillStyle = COLOR_SLOT_BG;
        drawRoundedRect(ctx, leftCx - vSlotHalfW, leftCy - vSlotHalfH, vSlotHalfW * 2, vSlotHalfH * 2, vSlotHalfW);
        ctx.fill();

        if (Math.abs(leftNorm) > 0.02) {
            const endY = leftCy - leftNorm * maxTravel;
            const barHalfW = vSlotHalfW * 0.55;
            ctx.fillStyle = leftNorm > 0 ? COLOR_FORWARD : COLOR_REVERSE;
            ctx.globalAlpha = 0.72;
            drawRoundedRect(
                ctx,
                leftCx - barHalfW,
                Math.min(leftCy, endY),
                barHalfW * 2,
                Math.abs(endY - leftCy),
                barHalfW
            );
            ctx.fill();
            ctx.globalAlpha = 1;
        }

        drawVerticalGuideLabel(ctx, leftCx, leftCy - wellRadius - 10, true, 'İLERİ', leftDir > 0, COLOR_FORWARD, labelSize);
        drawVerticalGuideLabel(ctx, leftCx, leftCy + wellRadius + labelSize + 8, false, 'GERİ', leftDir < 0, COLOR_REVERSE, labelSize);

        drawThumbcap(ctx, leftCx, leftCy - leftNorm * maxTravel, leftEngaged, leftActiveColor);

        // Sağ Çubuk: Yön (Sol / Sağ)
        const rightNorm = extActive ? (externalState.visualSteering || 0) : tracker.rightVisualNorm;
        const rightDir = extActive
            ? (rightNorm > 0.01 ? 1 : (rightNorm < -0.01 ? -1 : 0))
            : (tracker.steering > 0 ? 1 : (tracker.steering < 0 ? -1 : 0));
        const rightActiveColor = braking ? COLOR_BRAKE : (rightDir !== 0 ? COLOR_STEER : null);
        const rightEngaged = extActive
            ? (braking || Math.abs(rightNorm) > 0.01)
            : tracker.isRightActive();
        const rightGlowAmount = braking ? Math.max(Math.abs(rightNorm), 0.75) : Math.abs(rightNorm);

        drawWell(ctx, rightCx, rightCy, rightActiveColor, rightGlowAmount, rightEngaged);

        const hSlotHalfW = maxTravel + knobRadius * 0.35;
        const hSlotHalfH = knobRadius * 0.42;
        ctx.fillStyle = COLOR_SLOT_BG;
        drawRoundedRect(ctx, rightCx - hSlotHalfW, rightCy - hSlotHalfH, hSlotHalfW * 2, hSlotHalfH * 2, hSlotHalfH);
        ctx.fill();

        if (Math.abs(rightNorm) > 0.02) {
            const endX = rightCx + rightNorm * maxTravel;
            const barHalfH = hSlotHalfH * 0.55;
            ctx.fillStyle = COLOR_STEER;
            ctx.globalAlpha = 0.72;
            drawRoundedRect(
                ctx,
                Math.min(rightCx, endX),
                rightCy - barHalfH,
                Math.abs(endX - rightCx),
                barHalfH * 2,
                barHalfH
            );
            ctx.fill();
            ctx.globalAlpha = 1;
        }

        const halfW = w / 2;
        const leftLabelX = Math.max(halfW + 34, rightCx - wellRadius + 18);
        const rightLabelX = Math.min(w - 34, rightCx + wellRadius - 18);
        drawHorizontalGuideLabel(ctx, leftLabelX, rightCy - wellRadius - 10, true, 'SOL', rightDir < 0, labelSize);
        drawHorizontalGuideLabel(ctx, rightLabelX, rightCy - wellRadius - 10, false, 'SAĞ', rightDir > 0, labelSize);

        drawThumbcap(ctx, rightCx + rightNorm * maxTravel, rightCy, rightEngaged, rightActiveColor);

        drawGamepadHud(ctx, w, h);
    }

    const controller = attachTouchCanvas(canvas, {
        onResize: layout,
        onDown(pointerId, x, y) {
            if (tracker.onPointerDown(pointerId, x, y)) {
                triggerHapticTick();
            }
            emitIfChanged();
        },
        onMove(pointerId, x, y) {
            const prevT = tracker.throttle;
            const prevS = tracker.steering;
            tracker.onPointerMove(pointerId, x, y);
            if ((prevT === 0 && tracker.throttle !== 0) || (prevS === 0 && tracker.steering !== 0)) {
                triggerHapticTick();
            }
            emitIfChanged();
        },
        onUp(pointerId) {
            tracker.onPointerUp(pointerId);
            emitIfChanged();
        },
        onReset() {
            tracker.clearAll();
            emitIfChanged();
        },
        onDraw: draw
    });

    return {
        ...controller,
        setExternalState(nextState) {
            const normalized = nextState && nextState.connected ? { ...nextState } : null;
            const sig = normalized
                ? `${normalized.active ? 1 : 0}|${Math.round((normalized.visualThrottle || 0) * 100)}|${Math.round((normalized.visualSteering || 0) * 100)}|${normalized.braking ? 1 : 0}|${normalized.turboActive ? 1 : 0}|${normalized.precisionActive ? 1 : 0}|${normalized.profileLabel || ''}|${normalized.speedPercent || 100}|${Math.round((normalized.l2 || 0) * 40)}|${Math.round((normalized.r2 || 0) * 40)}`
                : '';
            if (sig === lastExtSignature) return;
            lastExtSignature = sig;
            externalState = normalized;
            controller.redraw();
        }
    };
}
