package com.robotkonsol.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import com.robotkonsol.app.pad.DualJoystickTracker;

/**
 * PlayStation kollarındaki çift analog çubuk mantığında çoklu dokunmatik kontrol yüzeyi.
 *
 * Sol çubuk: İleri / Geri oransal gaz kontrolü
 * Sağ çubuk: Sol / Sağ oransal dönüş kontrolü
 */
public class DualJoystickView extends View {

    public interface OnAnalogCommandListener {
        void onAnalogChanged(int throttle, int steering);
    }

    private static final int COLOR_WELL_BG = Color.parseColor("#111C33");
    private static final int COLOR_WELL_BORDER = Color.parseColor("#243452");
    private static final int COLOR_SLOT_BG = Color.parseColor("#0A101E");
    private static final int COLOR_KNOB_BODY = Color.parseColor("#334155");
    private static final int COLOR_KNOB_BODY_ACTIVE = Color.parseColor("#475569");
    private static final int COLOR_KNOB_CAP = Color.parseColor("#1E293B");
    private static final int COLOR_KNOB_INNER_RING = Color.parseColor("#64748B");

    private static final int COLOR_FORWARD = Color.parseColor("#10B981");
    private static final int COLOR_REVERSE = Color.parseColor("#F97316");
    private static final int COLOR_STEER = Color.parseColor("#3B82F6");
    private static final int COLOR_BRAKE = Color.parseColor("#EF4444");
    private static final int COLOR_LABEL_IDLE = Color.parseColor("#94A3B8");

    private final DualJoystickTracker tracker = new DualJoystickTracker();
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrowPath = new Path();
    private final RectF slotRect = new RectF();
    private final RectF arcRect = new RectF();

    private float leftCx;
    private float leftCy;
    private float rightCx;
    private float rightCy;
    private float wellRadius;
    private float knobRadius;
    private float maxTravel;

    private OnAnalogCommandListener listener;
    private int lastThrottle = 0;
    private int lastSteering = 0;

    private boolean externalConnected = false;
    private boolean externalActive = false;
    private float externalLeftNorm = 0f;
    private float externalRightNorm = 0f;
    private boolean externalBraking = false;
    private String externalHudLine = "";
    private float externalL2 = 0f;
    private float externalR2 = 0f;
    private String lastExternalSignature = "";

    public DualJoystickView(Context context) {
        super(context);
        init();
    }

    public DualJoystickView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public DualJoystickView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setHapticFeedbackEnabled(true);
        strokePaint.setStyle(Paint.Style.STROKE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
    }

    public void setOnAnalogCommandListener(OnAnalogCommandListener listener) {
        this.listener = listener;
    }

    public void resetTouches() {
        tracker.clearAll();
        notifyIfChanged();
        invalidate();
    }

    public void setExternalState(
        boolean connected,
        boolean active,
        float leftNorm,
        float rightNorm,
        boolean braking,
        String hudLine,
        float l2,
        float r2
    ) {
        String safeHud = hudLine != null ? hudLine : "";
        String sig = (connected ? "1" : "0")
            + "|" + (active ? "1" : "0")
            + "|" + Math.round(leftNorm * 100f)
            + "|" + Math.round(rightNorm * 100f)
            + "|" + (braking ? "1" : "0")
            + "|" + safeHud
            + "|" + Math.round(l2 * 40f)
            + "|" + Math.round(r2 * 40f);
        if (sig.equals(lastExternalSignature)) {
            return;
        }
        lastExternalSignature = sig;
        this.externalConnected = connected;
        this.externalActive = connected && active;
        this.externalLeftNorm = leftNorm;
        this.externalRightNorm = rightNorm;
        this.externalBraking = braking;
        this.externalHudLine = safeHud;
        this.externalL2 = Math.max(0f, Math.min(1f, l2));
        this.externalR2 = Math.max(0f, Math.min(1f, r2));
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (w <= 0 || h <= 0) {
            return;
        }

        float halfW = w / 2f;
        float labelBand = Math.max(dp(38), h * 0.135f);
        float maxByHeight = (h - 2f * labelBand) * 0.5f;
        float maxByWidth = (halfW - dp(32)) * 0.44f;

        wellRadius = Math.max(dp(44), Math.min(maxByHeight, maxByWidth));
        knobRadius = wellRadius * 0.39f;
        maxTravel = wellRadius - knobRadius - dp(6);

        leftCx = halfW * 0.5f;
        leftCy = h * 0.5f;
        rightCx = halfW + halfW * 0.5f;
        rightCy = h * 0.5f;

        tracker.setGeometry(leftCx, leftCy, rightCx, rightCy, maxTravel, halfW);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int prevThrottle = tracker.getThrottle();
        int prevSteering = tracker.getSteering();
        int action = event.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int index = event.getActionIndex();
                int pointerId = event.getPointerId(index);
                if (tracker.onPointerDown(pointerId, event.getX(index), event.getY(index))) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                for (int i = 0; i < event.getPointerCount(); i++) {
                    tracker.onPointerMove(event.getPointerId(i), event.getX(i), event.getY(i));
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int index = event.getActionIndex();
                tracker.onPointerUp(event.getPointerId(index));
                break;
            }
            case MotionEvent.ACTION_CANCEL: {
                tracker.clearAll();
                break;
            }
            default:
                return super.onTouchEvent(event);
        }

        boolean crossedOutOfDeadzone =
            (prevThrottle == 0 && tracker.getThrottle() != 0)
                || (prevSteering == 0 && tracker.getSteering() != 0);
        if (crossedOutOfDeadzone) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }

        notifyIfChanged();
        invalidate();
        return true;
    }

    private void notifyIfChanged() {
        int t = tracker.getThrottle();
        int s = tracker.getSteering();
        if (t != lastThrottle || s != lastSteering) {
            lastThrottle = t;
            lastSteering = s;
            if (listener != null) {
                listener.onAnalogChanged(t, s);
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (wellRadius <= 0) {
            return;
        }

        boolean extActive = externalConnected && externalActive;
        drawThrottleStick(canvas, extActive);
        drawSteeringStick(canvas, extActive);
        if (externalConnected) {
            drawGamepadHud(canvas, getWidth(), getHeight());
        }
    }

    private void drawThrottleStick(Canvas canvas, boolean extActive) {
        float norm = extActive ? externalLeftNorm : tracker.getLeftVisualNormalized(); // +1 yukarı, -1 aşağı
        boolean braking = extActive && externalBraking;
        int dir = extActive
            ? (norm > 0.01f ? 1 : (norm < -0.01f ? -1 : 0))
            : Integer.compare(tracker.getThrottle(), 0);
        int activeColor = braking
            ? COLOR_BRAKE
            : (dir > 0 ? COLOR_FORWARD : (dir < 0 ? COLOR_REVERSE : Color.TRANSPARENT));
        boolean engaged = extActive ? (braking || Math.abs(norm) > 0.01f) : tracker.isLeftActive();
        float glowAmount = braking ? Math.max(Math.abs(norm), 0.75f) : Math.abs(norm);

        drawStickWell(canvas, leftCx, leftCy, activeColor, glowAmount, engaged);

        // Dikey kanal yuvası
        float slotHalfW = knobRadius * 0.42f;
        float slotHalfH = maxTravel + knobRadius * 0.35f;
        slotRect.set(leftCx - slotHalfW, leftCy - slotHalfH, leftCx + slotHalfW, leftCy + slotHalfH);
        fillPaint.setColor(COLOR_SLOT_BG);
        canvas.drawRoundRect(slotRect, slotHalfW, slotHalfW, fillPaint);

        // İtiş miktarını gösteren renkli dolgu çubuğu
        if (Math.abs(norm) > 0.02f) {
            fillPaint.setColor(norm > 0 ? COLOR_FORWARD : COLOR_REVERSE);
            fillPaint.setAlpha(180);
            float fillEndY = leftCy - norm * maxTravel;
            slotRect.set(
                leftCx - slotHalfW * 0.55f,
                Math.min(leftCy, fillEndY),
                leftCx + slotHalfW * 0.55f,
                Math.max(leftCy, fillEndY)
            );
            canvas.drawRoundRect(slotRect, slotHalfW * 0.55f, slotHalfW * 0.55f, fillPaint);
            fillPaint.setAlpha(255);
        }

        // Üst/Alt yön etiketleri
        float labelSize = Math.max(dp(13), Math.min(dp(19), wellRadius * 0.14f));
        textPaint.setTextSize(labelSize);

        drawVerticalGuideLabel(canvas, leftCx, leftCy - wellRadius - dp(10), true, "İLERİ", dir > 0, COLOR_FORWARD);
        drawVerticalGuideLabel(canvas, leftCx, leftCy + wellRadius + labelSize + dp(8), false, "GERİ", dir < 0, COLOR_REVERSE);

        // PlayStation analog başlığı
        float knobY = leftCy - norm * maxTravel;
        drawThumbstickCap(canvas, leftCx, knobY, engaged, activeColor);
    }

    private void drawSteeringStick(Canvas canvas, boolean extActive) {
        float norm = extActive ? externalRightNorm : tracker.getRightVisualNormalized(); // -1 sol, +1 sağ
        boolean braking = extActive && externalBraking;
        int dir = extActive
            ? (norm > 0.01f ? 1 : (norm < -0.01f ? -1 : 0))
            : Integer.compare(tracker.getSteering(), 0);
        int activeColor = braking ? COLOR_BRAKE : (dir != 0 ? COLOR_STEER : Color.TRANSPARENT);
        boolean engaged = extActive ? (braking || Math.abs(norm) > 0.01f) : tracker.isRightActive();
        float glowAmount = braking ? Math.max(Math.abs(norm), 0.75f) : Math.abs(norm);

        drawStickWell(canvas, rightCx, rightCy, activeColor, glowAmount, engaged);

        // Yatay kanal yuvası
        float slotHalfW = maxTravel + knobRadius * 0.35f;
        float slotHalfH = knobRadius * 0.42f;
        slotRect.set(rightCx - slotHalfW, rightCy - slotHalfH, rightCx + slotHalfW, rightCy + slotHalfH);
        fillPaint.setColor(COLOR_SLOT_BG);
        canvas.drawRoundRect(slotRect, slotHalfH, slotHalfH, fillPaint);

        // Sağa/Sola direksiyon dolgu çubuğu
        if (Math.abs(norm) > 0.02f) {
            fillPaint.setColor(COLOR_STEER);
            fillPaint.setAlpha(180);
            float fillEndX = rightCx + norm * maxTravel;
            slotRect.set(
                Math.min(rightCx, fillEndX),
                rightCy - slotHalfH * 0.55f,
                Math.max(rightCx, fillEndX),
                rightCy + slotHalfH * 0.55f
            );
            canvas.drawRoundRect(slotRect, slotHalfH * 0.55f, slotHalfH * 0.55f, fillPaint);
            fillPaint.setAlpha(255);
        }

        // Sol/Sağ yön etiketleri
        float labelSize = Math.max(dp(13), Math.min(dp(19), wellRadius * 0.14f));
        textPaint.setTextSize(labelSize);

        float halfW = getWidth() * 0.5f;
        float leftLabelX = Math.max(halfW + dp(36), rightCx - wellRadius + dp(18));
        float rightLabelX = Math.min(getWidth() - dp(36), rightCx + wellRadius - dp(18));
        drawHorizontalGuideLabel(canvas, leftLabelX, rightCy - wellRadius - dp(10), true, "SOL", dir < 0);
        drawHorizontalGuideLabel(canvas, rightLabelX, rightCy - wellRadius - dp(10), false, "SAĞ", dir > 0);

        // PlayStation analog başlığı
        float knobX = rightCx + norm * maxTravel;
        drawThumbstickCap(canvas, knobX, rightCy, engaged, activeColor);
    }

    private void drawGamepadHud(Canvas canvas, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        float barW = dp(38);
        float barH = dp(7);
        float pillH = dp(26);
        float pillY = h - pillH - dp(8);

        textPaint.setTextSize(dp(11.5f));
        String text = externalHudLine.isEmpty() ? "PS Kolu Hazır" : externalHudLine;
        float textW = textPaint.measureText(text);
        float totalW = Math.min(w - dp(20), textW + barW * 2f + dp(62));
        float pillX = (w - totalW) * 0.5f;

        slotRect.set(pillX, pillY, pillX + totalW, pillY + pillH);
        fillPaint.setColor(Color.argb(230, 15, 23, 42));
        canvas.drawRoundRect(slotRect, dp(13), dp(13), fillPaint);

        strokePaint.setStrokeWidth(dp(1));
        strokePaint.setColor(externalBraking ? COLOR_BRAKE : Color.parseColor("#26354D"));
        canvas.drawRoundRect(slotRect, dp(13), dp(13), strokePaint);

        // L2 sol bar
        float l2X = pillX + dp(10);
        float barY = pillY + (pillH - barH) * 0.5f;
        slotRect.set(l2X, barY, l2X + barW, barY + barH);
        fillPaint.setColor(COLOR_SLOT_BG);
        canvas.drawRoundRect(slotRect, dp(3.5f), dp(3.5f), fillPaint);
        if (externalL2 > 0.03f) {
            slotRect.set(l2X, barY, l2X + Math.max(dp(4), barW * externalL2), barY + barH);
            fillPaint.setColor(COLOR_REVERSE);
            canvas.drawRoundRect(slotRect, dp(3.5f), dp(3.5f), fillPaint);
        }

        // Orta metin
        textPaint.setColor(externalBraking ? COLOR_BRAKE : Color.parseColor("#E2E8F0"));
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textBaseline = pillY + pillH * 0.5f - (fm.ascent + fm.descent) * 0.5f;
        canvas.drawText(text, w * 0.5f, textBaseline, textPaint);

        // R2 sağ bar
        float r2X = pillX + totalW - barW - dp(10);
        slotRect.set(r2X, barY, r2X + barW, barY + barH);
        fillPaint.setColor(COLOR_SLOT_BG);
        canvas.drawRoundRect(slotRect, dp(3.5f), dp(3.5f), fillPaint);
        if (externalR2 > 0.03f) {
            slotRect.set(r2X, barY, r2X + Math.max(dp(4), barW * externalR2), barY + barH);
            fillPaint.setColor(COLOR_FORWARD);
            canvas.drawRoundRect(slotRect, dp(3.5f), dp(3.5f), fillPaint);
        }
    }

    private void drawStickWell(
        Canvas canvas,
        float cx,
        float cy,
        int activeColor,
        float normAbs,
        boolean engaged
    ) {
        fillPaint.setColor(COLOR_WELL_BG);
        canvas.drawCircle(cx, cy, wellRadius, fillPaint);

        strokePaint.setStrokeWidth(dp(4));
        strokePaint.setColor(engaged ? Color.parseColor("#334155") : COLOR_WELL_BORDER);
        canvas.drawCircle(cx, cy, wellRadius, strokePaint);

        // Merkez referans halkası
        strokePaint.setStrokeWidth(dp(1.5f));
        strokePaint.setColor(Color.parseColor("#1E293B"));
        canvas.drawCircle(cx, cy, knobRadius * 0.55f, strokePaint);

        // Güç oranına göre parlak dış halka
        if (activeColor != Color.TRANSPARENT && normAbs > 0.05f) {
            strokePaint.setStrokeWidth(dp(4.5f));
            strokePaint.setColor(activeColor);
            strokePaint.setAlpha(Math.min(255, (int) (90 + 165 * normAbs)));
            arcRect.set(cx - wellRadius, cy - wellRadius, cx + wellRadius, cy + wellRadius);
            canvas.drawCircle(cx, cy, wellRadius, strokePaint);
            strokePaint.setAlpha(255);
        }
    }

    private void drawThumbstickCap(
        Canvas canvas,
        float cx,
        float cy,
        boolean active,
        int glowColor
    ) {
        // Hafif gölge
        fillPaint.setColor(Color.argb(120, 0, 0, 0));
        canvas.drawCircle(cx, cy + dp(5), knobRadius, fillPaint);

        // Dış kauçuk gövde
        fillPaint.setColor(active ? COLOR_KNOB_BODY_ACTIVE : COLOR_KNOB_BODY);
        canvas.drawCircle(cx, cy, knobRadius, fillPaint);

        // PlayStation içbükey başlık
        fillPaint.setColor(COLOR_KNOB_CAP);
        canvas.drawCircle(cx, cy, knobRadius * 0.78f, fillPaint);

        // İç tutuş halkası
        strokePaint.setStrokeWidth(dp(2));
        strokePaint.setColor(COLOR_KNOB_INNER_RING);
        canvas.drawCircle(cx, cy, knobRadius * 0.50f, strokePaint);

        // Aktif parlak dış kenar
        strokePaint.setStrokeWidth(dp(3));
        strokePaint.setColor(glowColor != Color.TRANSPARENT ? glowColor : Color.parseColor("#475569"));
        canvas.drawCircle(cx, cy, knobRadius, strokePaint);
    }

    private void drawVerticalGuideLabel(
        Canvas canvas,
        float cx,
        float textBaselineY,
        boolean pointingUp,
        String text,
        boolean active,
        int activeColor
    ) {
        textPaint.setColor(active ? activeColor : COLOR_LABEL_IDLE);
        float textW = textPaint.measureText(text);
        float arrowSize = dp(10);
        float arrowCx = cx - textW * 0.5f - arrowSize - dp(4);
        float arrowCy = textBaselineY - textPaint.getTextSize() * 0.36f;

        fillPaint.setColor(active ? activeColor : COLOR_LABEL_IDLE);
        arrowPath.reset();
        if (pointingUp) {
            arrowPath.moveTo(arrowCx, arrowCy - arrowSize * 0.55f);
            arrowPath.lineTo(arrowCx + arrowSize * 0.6f, arrowCy + arrowSize * 0.45f);
            arrowPath.lineTo(arrowCx - arrowSize * 0.6f, arrowCy + arrowSize * 0.45f);
        } else {
            arrowPath.moveTo(arrowCx, arrowCy + arrowSize * 0.55f);
            arrowPath.lineTo(arrowCx + arrowSize * 0.6f, arrowCy - arrowSize * 0.45f);
            arrowPath.lineTo(arrowCx - arrowSize * 0.6f, arrowCy - arrowSize * 0.45f);
        }
        arrowPath.close();
        canvas.drawPath(arrowPath, fillPaint);
        canvas.drawText(text, cx + arrowSize * 0.4f, textBaselineY, textPaint);
    }

    private void drawHorizontalGuideLabel(
        Canvas canvas,
        float cx,
        float textBaselineY,
        boolean pointingLeft,
        String text,
        boolean active
    ) {
        int color = active ? COLOR_STEER : COLOR_LABEL_IDLE;
        textPaint.setColor(color);
        fillPaint.setColor(color);

        float textW = textPaint.measureText(text);
        float arrowSize = dp(10);
        float arrowCy = textBaselineY - textPaint.getTextSize() * 0.36f;
        float arrowCx = pointingLeft
            ? cx - textW * 0.5f - arrowSize - dp(4)
            : cx + textW * 0.5f + arrowSize + dp(4);

        arrowPath.reset();
        if (pointingLeft) {
            arrowPath.moveTo(arrowCx - arrowSize * 0.55f, arrowCy);
            arrowPath.lineTo(arrowCx + arrowSize * 0.45f, arrowCy - arrowSize * 0.6f);
            arrowPath.lineTo(arrowCx + arrowSize * 0.45f, arrowCy + arrowSize * 0.6f);
        } else {
            arrowPath.moveTo(arrowCx + arrowSize * 0.55f, arrowCy);
            arrowPath.lineTo(arrowCx - arrowSize * 0.45f, arrowCy - arrowSize * 0.6f);
            arrowPath.lineTo(arrowCx - arrowSize * 0.45f, arrowCy + arrowSize * 0.6f);
        }
        arrowPath.close();
        canvas.drawPath(arrowPath, fillPaint);
        canvas.drawText(text, cx, textBaselineY, textPaint);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
