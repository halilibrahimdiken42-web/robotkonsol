export function triggerHapticTick() {
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
        try {
            navigator.vibrate(12);
        } catch {
        }
    }
}

export function drawRoundedRect(ctx, x, y, w, h, radius) {
    const r = Math.min(radius, w / 2, h / 2);
    ctx.beginPath();
    ctx.moveTo(x + r, y);
    ctx.lineTo(x + w - r, y);
    ctx.quadraticCurveTo(x + w, y, x + w, y + r);
    ctx.lineTo(x + w, y + h - r);
    ctx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
    ctx.lineTo(x + r, y + h);
    ctx.quadraticCurveTo(x, y + h, x, y + h - r);
    ctx.lineTo(x, y + r);
    ctx.quadraticCurveTo(x, y, x + r, y);
    ctx.closePath();
}

/**
 * Canvas boyutunu devicePixelRatio'ya göre keskin tutar ve iOS/Android
 * çoklu dokunma olaylarını varsayılan tarayıcı kaydırma/yakınlaştırma olmadan bağlar.
 */
export function attachTouchCanvas(canvas, handlers) {
    let width = 0;
    let height = 0;

    function resize() {
        const host = canvas.parentElement || canvas;
        const rect = host.getBoundingClientRect();
        const maxW = typeof window !== 'undefined' && window.innerWidth ? window.innerWidth : rect.width;
        const maxH = typeof window !== 'undefined' && window.innerHeight ? window.innerHeight : rect.height;
        const cssW = Math.min(rect.width, maxW);
        const cssH = Math.min(rect.height, maxH);
        if (cssW <= 0 || cssH <= 0) return;
        const dpr = Math.min(window.devicePixelRatio || 1, 3);
        const targetW = Math.round(cssW * dpr);
        const targetH = Math.round(cssH * dpr);
        if (canvas.width !== targetW || canvas.height !== targetH) {
            canvas.width = targetW;
            canvas.height = targetH;
        }
        width = cssW;
        height = cssH;
        const ctx = canvas.getContext('2d');
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        if (handlers.onResize) {
            handlers.onResize(width, height);
        }
        handlers.onDraw(ctx, width, height);
    }

    function getLocalPoint(e) {
        const rect = canvas.getBoundingClientRect();
        return {
            x: e.clientX - rect.left,
            y: e.clientY - rect.top
        };
    }

    function redraw() {
        if (width <= 0 || height <= 0) return;
        const ctx = canvas.getContext('2d');
        handlers.onDraw(ctx, width, height);
    }

    const activeIds = new Set();

    canvas.addEventListener('pointerdown', (e) => {
        if (e.button !== undefined && e.button !== 0 && e.pointerType === 'mouse') {
            return;
        }
        e.preventDefault();
        activeIds.add(e.pointerId);
        try {
            canvas.setPointerCapture(e.pointerId);
        } catch {
        }
        const pt = getLocalPoint(e);
        handlers.onDown(e.pointerId, pt.x, pt.y);
        redraw();
    });

    const handleMove = (e) => {
        if (!activeIds.has(e.pointerId)) return;
        e.preventDefault();
        const pt = getLocalPoint(e);
        handlers.onMove(e.pointerId, pt.x, pt.y);
        redraw();
    };

    const handleUp = (e) => {
        if (!activeIds.has(e.pointerId)) return;
        activeIds.delete(e.pointerId);
        try {
            if (canvas.hasPointerCapture(e.pointerId)) {
                canvas.releasePointerCapture(e.pointerId);
            }
        } catch {
        }
        handlers.onUp(e.pointerId);
        redraw();
    };

    canvas.addEventListener('pointermove', handleMove);
    canvas.addEventListener('pointerup', handleUp);
    canvas.addEventListener('pointercancel', handleUp);
    window.addEventListener('pointerup', handleUp);
    window.addEventListener('pointercancel', handleUp);

    const handleGlobalTouchReset = (e) => {
        if (e.touches && e.touches.length === 0 && activeIds.size > 0) {
            activeIds.clear();
            handlers.onReset();
            redraw();
        }
    };
    window.addEventListener('touchend', handleGlobalTouchReset, { passive: true });
    window.addEventListener('touchcancel', handleGlobalTouchReset, { passive: true });

    // iOS Safari / Bluefy varsayılan kaydırma ve uzun basma menülerini engelle
    const preventTouch = (e) => e.preventDefault();
    canvas.addEventListener('touchstart', preventTouch, { passive: false });
    canvas.addEventListener('touchmove', preventTouch, { passive: false });
    canvas.addEventListener('contextmenu', preventTouch);

    if (typeof ResizeObserver !== 'undefined') {
        const observer = new ResizeObserver(() => resize());
        observer.observe(canvas.parentElement || canvas);
    } else {
        window.addEventListener('resize', resize);
    }

    requestAnimationFrame(resize);

    return {
        resize,
        redraw,
        reset() {
            activeIds.clear();
            handlers.onReset();
            redraw();
        }
    };
}
