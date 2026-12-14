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

import com.robotkonsol.app.pad.ControlPadTracker;
import com.robotkonsol.app.pad.PadButton;

import java.util.EnumSet;

/**
 * Çocukların kullanımına özel tam ekran çoklu dokunmatik kontrol yüzeyi.
 *
 * Sol el bölgesinde yalnızca İLERİ / GERİ,
 * Sağ el bölgesinde yalnızca SOL / SAĞ butonları bulunur.
 */
public class RobotPadView extends View {

    public interface OnCommandChangeListener {
        void onCommandChanged(int commandMask);
    }

    private static final class ButtonSpec {
        final PadButton button;
        final String label;
        final int lipColor;
        final int idleColor;
        final int pressedColor;
        final int glowColor;
        final RectF drawRect = new RectF();
        final RectF hitRect = new RectF();

        ButtonSpec(
            PadButton button,
            String label,
            int lipColor,
            int idleColor,
            int pressedColor,
            int glowColor
        ) {
            this.button = button;
            this.label = label;
            this.lipColor = lipColor;
            this.idleColor = idleColor;
            this.pressedColor = pressedColor;
            this.glowColor = glowColor;
        }
    }

    private final ControlPadTracker tracker = new ControlPadTracker();
    private final ButtonSpec[] buttons = new ButtonSpec[] {
        new ButtonSpec(
            PadButton.UP,
            "İLERİ",
            Color.parseColor("#047857"),
            Color.parseColor("#10B981"),
            Color.parseColor("#34D399"),
            Color.parseColor("#A7F3D0")
        ),
        new ButtonSpec(
            PadButton.DOWN,
            "GERİ",
            Color.parseColor("#C2410C"),
            Color.parseColor("#F97316"),
            Color.parseColor("#FB923C"),
            Color.parseColor("#FED7AA")
        ),
        new ButtonSpec(
            PadButton.LEFT,
            "SOL",
            Color.parseColor("#1D4ED8"),
            Color.parseColor("#2563EB"),
            Color.parseColor("#60A5FA"),
            Color.parseColor("#BFDBFE")
        ),
        new ButtonSpec(
            PadButton.RIGHT,
            "SAĞ",
            Color.parseColor("#1D4ED8"),
            Color.parseColor("#2563EB"),
            Color.parseColor("#60A5FA"),
            Color.parseColor("#BFDBFE")
        )
    };

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrowPath = new Path();
    private final RectF tempRect = new RectF();

    private OnCommandChangeListener commandChangeListener;
    private int lastMask = 0;

    public RobotPadView(Context context) {
        super(context);
        init();
    }

    public RobotPadView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public RobotPadView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setHapticFeedbackEnabled(true);

        strokePaint.setStyle(Paint.Style.STROKE);

        arrowPaint.setStyle(Paint.Style.FILL_AND_STROKE);
        arrowPaint.setColor(Color.WHITE);
        arrowPaint.setStrokeJoin(Paint.Join.ROUND);
        arrowPaint.setStrokeCap(Paint.Cap.ROUND);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
    }

    public void setOnCommandChangeListener(OnCommandChangeListener listener) {
        this.commandChangeListener = listener;
    }

    public void resetTouches() {
        int newMask = tracker.clearAll();
        if (newMask != lastMask) {
            lastMask = newMask;
            if (commandChangeListener != null) {
                commandChangeListener.onCommandChanged(newMask);
            }
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (w <= 0 || h <= 0) {
            return;
        }

        float minDim = Math.min(w, h);
        float hMargin = Math.max(dp(16), w * 0.025f);
        float vMargin = Math.max(dp(14), h * 0.045f);
        float centerGap = Math.max(dp(40), w * 0.075f);
        float btnGap = Math.max(dp(16), minDim * 0.045f);

        float zoneWidth = (w - 2f * hMargin - centerGap) / 2f;
        float zoneHeight = h - 2f * vMargin;

        // Sol El: İleri (üst) ve Geri (alt)
        float leftBtnHeight = (zoneHeight - btnGap) / 2f;
        buttons[0].drawRect.set(
            hMargin,
            vMargin,
            hMargin + zoneWidth,
            vMargin + leftBtnHeight
        );
        buttons[1].drawRect.set(
            hMargin,
            vMargin + leftBtnHeight + btnGap,
            hMargin + zoneWidth,
            h - vMargin
        );

        // Sağ El: Sol ve Sağ (yan yana)
        float rightStart = hMargin + zoneWidth + centerGap;
        float rightBtnWidth = (zoneWidth - btnGap) / 2f;
        buttons[2].drawRect.set(
            rightStart,
            vMargin,
            rightStart + rightBtnWidth,
            h - vMargin
        );
        buttons[3].drawRect.set(
            rightStart + rightBtnWidth + btnGap,
            vMargin,
            rightStart + zoneWidth,
            h - vMargin
        );

        float hitPadding = btnGap * 0.35f;
        for (ButtonSpec spec : buttons) {
            spec.hitRect.set(
                spec.drawRect.left - hitPadding,
                spec.drawRect.top - hitPadding,
                spec.drawRect.right + hitPadding,
                spec.drawRect.bottom + hitPadding
            );
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        EnumSet<PadButton> previouslyPressed = tracker.getPressedButtons();
        int action = event.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int index = event.getActionIndex();
                int pointerId = event.getPointerId(index);
                PadButton hit = hitTest(event.getX(index), event.getY(index));
                tracker.onPointerDown(pointerId, hit);
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int pointerId = event.getPointerId(i);
                    PadButton hit = hitTest(event.getX(i), event.getY(i));
                    tracker.onPointerMove(pointerId, hit);
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int index = event.getActionIndex();
                int pointerId = event.getPointerId(index);
                tracker.onPointerUp(pointerId);
                break;
            }
            case MotionEvent.ACTION_CANCEL: {
                tracker.clearAll();
                break;
            }
            default:
                return super.onTouchEvent(event);
        }

        EnumSet<PadButton> nowPressed = tracker.getPressedButtons();
        for (PadButton btn : nowPressed) {
            if (!previouslyPressed.contains(btn)) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                break;
            }
        }

        int newMask = tracker.getCommandMask();
        if (newMask != lastMask) {
            lastMask = newMask;
            if (commandChangeListener != null) {
                commandChangeListener.onCommandChanged(newMask);
            }
        }

        invalidate();
        return true;
    }

    private PadButton hitTest(float x, float y) {
        for (ButtonSpec spec : buttons) {
            if (spec.hitRect.contains(x, y)) {
                return spec.button;
            }
        }
        return null;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float lipDepth = dp(8);
        float pressOffset = dp(5);
        float cornerRadius = Math.min(dp(26), Math.min(getWidth(), getHeight()) * 0.08f);

        for (ButtonSpec spec : buttons) {
            boolean pressed = tracker.isPressed(spec.button);
            drawButton(canvas, spec, pressed, lipDepth, pressOffset, cornerRadius);
        }
    }

    private void drawButton(
        Canvas canvas,
        ButtonSpec spec,
        boolean pressed,
        float lipDepth,
        float pressOffset,
        float cornerRadius
    ) {
        RectF base = spec.drawRect;
        if (base.isEmpty()) {
            return;
        }

        // Alt 3D taban (düğme derinliği)
        fillPaint.setColor(spec.lipColor);
        tempRect.set(base.left, base.top + lipDepth, base.right, base.bottom);
        canvas.drawRoundRect(tempRect, cornerRadius, cornerRadius, fillPaint);

        // Üst düğme yüzeyi (basılınca aşağı iner ve parlar)
        float topShift = pressed ? pressOffset : 0f;
        tempRect.set(
            base.left,
            base.top + topShift,
            base.right,
            base.bottom - lipDepth + topShift
        );
        fillPaint.setColor(pressed ? spec.pressedColor : spec.idleColor);
        canvas.drawRoundRect(tempRect, cornerRadius, cornerRadius, fillPaint);

        // Basılıyken parlak çerçeve
        if (pressed) {
            strokePaint.setStrokeWidth(dp(4));
            strokePaint.setColor(spec.glowColor);
            canvas.drawRoundRect(tempRect, cornerRadius, cornerRadius, strokePaint);
        }

        // Ok ikonu ve Türkçe etiket
        float minSide = Math.min(tempRect.width(), tempRect.height());
        float arrowSize = Math.max(dp(24), Math.min(dp(56), minSide * 0.32f));
        float labelSize = Math.max(dp(14), Math.min(dp(28), minSide * 0.16f));

        textPaint.setTextSize(labelSize);
        float cx = tempRect.centerX();
        float contentCenterY = tempRect.centerY();
        float arrowCenterY = contentCenterY - labelSize * 0.55f;

        drawArrow(canvas, spec.button, cx, arrowCenterY, arrowSize);

        float textBaseline = arrowCenterY + arrowSize * 0.62f + labelSize * 0.95f;
        canvas.drawText(spec.label, cx, textBaseline, textPaint);
    }

    private void drawArrow(Canvas canvas, PadButton direction, float cx, float cy, float size) {
        float half = size * 0.48f;
        arrowPath.reset();
        arrowPaint.setStrokeWidth(Math.max(dp(4), size * 0.12f));

        switch (direction) {
            case UP:
                arrowPath.moveTo(cx, cy - half);
                arrowPath.lineTo(cx + half, cy + half * 0.65f);
                arrowPath.lineTo(cx - half, cy + half * 0.65f);
                arrowPath.close();
                break;
            case DOWN:
                arrowPath.moveTo(cx, cy + half);
                arrowPath.lineTo(cx + half, cy - half * 0.65f);
                arrowPath.lineTo(cx - half, cy - half * 0.65f);
                arrowPath.close();
                break;
            case LEFT:
                arrowPath.moveTo(cx - half, cy);
                arrowPath.lineTo(cx + half * 0.65f, cy - half);
                arrowPath.lineTo(cx + half * 0.65f, cy + half);
                arrowPath.close();
                break;
            case RIGHT:
                arrowPath.moveTo(cx + half, cy);
                arrowPath.lineTo(cx - half * 0.65f, cy - half);
                arrowPath.lineTo(cx - half * 0.65f, cy + half);
                arrowPath.close();
                break;
        }
        canvas.drawPath(arrowPath, arrowPaint);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
