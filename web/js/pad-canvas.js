import { ControlPadTracker, PadButton } from './control-logic.js';
import { attachTouchCanvas, drawRoundedRect, triggerHapticTick } from './canvas-utils.js';

const BUTTON_SPECS = [
    {
        button: PadButton.UP,
        label: 'İLERİ',
        lipColor: '#047857',
        idleColor: '#10B981',
        pressedColor: '#34D399',
        glowColor: '#A7F3D0'
    },
    {
        button: PadButton.DOWN,
        label: 'GERİ',
        lipColor: '#C2410C',
        idleColor: '#F97316',
        pressedColor: '#FB923C',
        glowColor: '#FED7AA'
    },
    {
        button: PadButton.LEFT,
        label: 'SOL',
        lipColor: '#1D4ED8',
        idleColor: '#2563EB',
        pressedColor: '#60A5FA',
        glowColor: '#BFDBFE'
    },
    {
        button: PadButton.RIGHT,
        label: 'SAĞ',
        lipColor: '#1D4ED8',
        idleColor: '#2563EB',
        pressedColor: '#60A5FA',
        glowColor: '#BFDBFE'
    }
];

export function createRobotPadController(canvas, onCommandChange) {
    const tracker = new ControlPadTracker();
    const rects = new Map();
    const hitRects = new Map();
    let lastMask = 0;

    function layout(w, h) {
        const minDim = Math.min(w, h);
        const hMargin = Math.max(14, w * 0.025);
        const vMargin = Math.max(12, h * 0.045);
        const centerGap = Math.max(32, w * 0.075);
        const btnGap = Math.max(14, minDim * 0.045);

        const zoneWidth = (w - 2 * hMargin - centerGap) / 2;
        const zoneHeight = h - 2 * vMargin;
        const leftBtnHeight = (zoneHeight - btnGap) / 2;

        rects.set(PadButton.UP, {
            x: hMargin,
            y: vMargin,
            w: zoneWidth,
            h: leftBtnHeight
        });
        rects.set(PadButton.DOWN, {
            x: hMargin,
            y: vMargin + leftBtnHeight + btnGap,
            w: zoneWidth,
            h: leftBtnHeight
        });

        const rightStart = hMargin + zoneWidth + centerGap;
        const rightBtnWidth = (zoneWidth - btnGap) / 2;
        rects.set(PadButton.LEFT, {
            x: rightStart,
            y: vMargin,
            w: rightBtnWidth,
            h: zoneHeight
        });
        rects.set(PadButton.RIGHT, {
            x: rightStart + rightBtnWidth + btnGap,
            y: vMargin,
            w: rightBtnWidth,
            h: zoneHeight
        });

        const hitPad = btnGap * 0.35;
        for (const [btn, r] of rects.entries()) {
            hitRects.set(btn, {
                left: r.x - hitPad,
                top: r.y - hitPad,
                right: r.x + r.w + hitPad,
                bottom: r.y + r.h + hitPad
            });
        }
    }

    function hitTest(x, y) {
        for (const [btn, hr] of hitRects.entries()) {
            if (x >= hr.left && x <= hr.right && y >= hr.top && y <= hr.bottom) {
                return btn;
            }
        }
        return null;
    }

    function emitIfChanged() {
        const mask = tracker.getCommandMask();
        if (mask !== lastMask) {
            lastMask = mask;
            if (onCommandChange) onCommandChange(mask);
        }
    }

    function drawArrow(ctx, dir, cx, cy, size) {
        const half = size * 0.48;
        ctx.beginPath();
        if (dir === PadButton.UP) {
            ctx.moveTo(cx, cy - half);
            ctx.lineTo(cx + half, cy + half * 0.65);
            ctx.lineTo(cx - half, cy + half * 0.65);
        } else if (dir === PadButton.DOWN) {
            ctx.moveTo(cx, cy + half);
            ctx.lineTo(cx + half, cy - half * 0.65);
            ctx.lineTo(cx - half, cy - half * 0.65);
        } else if (dir === PadButton.LEFT) {
            ctx.moveTo(cx - half, cy);
            ctx.lineTo(cx + half * 0.65, cy - half);
            ctx.lineTo(cx + half * 0.65, cy + half);
        } else {
            ctx.moveTo(cx + half, cy);
            ctx.lineTo(cx - half * 0.65, cy - half);
            ctx.lineTo(cx - half * 0.65, cy + half);
        }
        ctx.closePath();
        ctx.fillStyle = '#FFFFFF';
        ctx.lineJoin = 'round';
        ctx.lineWidth = Math.max(4, size * 0.12);
        ctx.strokeStyle = '#FFFFFF';
        ctx.fill();
        ctx.stroke();
    }

    function draw(ctx, w, h) {
        ctx.clearRect(0, 0, w, h);
        const lipDepth = 8;
        const pressOffset = 5;
        const cornerRadius = Math.min(24, Math.min(w, h) * 0.08);

        for (const spec of BUTTON_SPECS) {
            const base = rects.get(spec.button);
            if (!base || base.w <= 0 || base.h <= 0) continue;
            const pressed = tracker.isPressed(spec.button);

            // Alt 3D taban
            ctx.fillStyle = spec.lipColor;
            drawRoundedRect(ctx, base.x, base.y + lipDepth, base.w, base.h - lipDepth, cornerRadius);
            ctx.fill();

            // Üst buton yüzeyi
            const topShift = pressed ? pressOffset : 0;
            const faceY = base.y + topShift;
            const faceH = base.h - lipDepth;
            ctx.fillStyle = pressed ? spec.pressedColor : spec.idleColor;
            drawRoundedRect(ctx, base.x, faceY, base.w, faceH, cornerRadius);
            ctx.fill();

            if (pressed) {
                ctx.lineWidth = 4;
                ctx.strokeStyle = spec.glowColor;
                ctx.stroke();
            }

            const minSide = Math.min(base.w, faceH);
            const arrowSize = Math.max(22, Math.min(54, minSide * 0.32));
            const labelSize = Math.max(13, Math.min(26, minSide * 0.16));

            const cx = base.x + base.w / 2;
            const cy = faceY + faceH / 2;
            const arrowCy = cy - labelSize * 0.55;

            drawArrow(ctx, spec.button, cx, arrowCy, arrowSize);

            ctx.fillStyle = '#FFFFFF';
            ctx.font = `700 ${labelSize}px system-ui, -apple-system, sans-serif`;
            ctx.textAlign = 'center';
            ctx.textBaseline = 'alphabetic';
            const textBaseline = arrowCy + arrowSize * 0.62 + labelSize * 0.95;
            ctx.fillText(spec.label, cx, textBaseline);
        }
    }

    return attachTouchCanvas(canvas, {
        onResize: layout,
        onDown(pointerId, x, y) {
            const prev = tracker.getPressedButtons();
            const hit = hitTest(x, y);
            tracker.onPointerDown(pointerId, hit);
            if (hit && !prev.has(hit)) {
                triggerHapticTick();
            }
            emitIfChanged();
        },
        onMove(pointerId, x, y) {
            const prev = tracker.getPressedButtons();
            const hit = hitTest(x, y);
            tracker.onPointerMove(pointerId, hit);
            if (hit && !prev.has(hit)) {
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
}
