package app.morphe.extension.gboard.liquid;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Translucent rounded liquid-glass {@link Drawable} fallback used across standard Android
 * devices (and alongside Honor's hardware glass when a software surface layer is needed).
 * Supports both light and dark themes plus responsive pressed state feedback.
 */
public final class LiquidGlassDrawable extends Drawable {

    public enum SurfaceKind {
        BODY,
        KEY,
        ACCENT_KEY,
        POPUP
    }

    private final SurfaceKind kind;
    private final boolean dark;
    private final float cornerRadiusPx;
    private final float strokeWidthPx;
    private final int fillTopColor;
    private final int fillBottomColor;
    private final int pressedOverlayColor;
    private final int rimColor;
    private final int sheenColor;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pressedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rectF = new RectF();
    private final RectF rimRectF = new RectF();

    private int lastGradientHeight = -1;
    private boolean pressed;

    public LiquidGlassDrawable(
            @NonNull SurfaceKind kind,
            boolean dark,
            float cornerRadiusPx,
            float strokeWidthPx,
            int accentColor) {
        this.kind = kind;
        this.dark = dark;
        this.cornerRadiusPx = Math.max(0f, cornerRadiusPx);
        this.strokeWidthPx = Math.max(1f, strokeWidthPx);

        if (dark) {
            switch (kind) {
                case BODY:
                    this.fillTopColor = 0xCC1E232D;
                    this.fillBottomColor = 0xB8141820;
                    this.rimColor = 0x42FFFFFF;
                    this.sheenColor = 0x1EFFFFFF;
                    this.pressedOverlayColor = 0x00000000;
                    break;
                case POPUP:
                    this.fillTopColor = 0xEC222732;
                    this.fillBottomColor = 0xE0171B24;
                    this.rimColor = 0x58FFFFFF;
                    this.sheenColor = 0x26FFFFFF;
                    this.pressedOverlayColor = 0x00000000;
                    break;
                case ACCENT_KEY:
                    this.fillTopColor = withAlpha(accentColor, 0x80);
                    this.fillBottomColor = withAlpha(accentColor, 0x5C);
                    this.rimColor = 0x66FFFFFF;
                    this.sheenColor = 0x28FFFFFF;
                    this.pressedOverlayColor = 0x30FFFFFF;
                    break;
                case KEY:
                default:
                    this.fillTopColor = 0x4AFFFFFF;
                    this.fillBottomColor = 0x2CFFFFFF;
                    this.rimColor = 0x4DFFFFFF;
                    this.sheenColor = 0x20FFFFFF;
                    this.pressedOverlayColor = 0x38FFFFFF;
                    break;
            }
        } else {
            switch (kind) {
                case BODY:
                    this.fillTopColor = 0xCCF4F7FC;
                    this.fillBottomColor = 0xB8E6EDF8;
                    this.rimColor = 0x9EFFFFFF;
                    this.sheenColor = 0x44FFFFFF;
                    this.pressedOverlayColor = 0x00000000;
                    break;
                case POPUP:
                    this.fillTopColor = 0xEBF7F9FD;
                    this.fillBottomColor = 0xDCECF1F9;
                    this.rimColor = 0xCCFFFFFF;
                    this.sheenColor = 0x52FFFFFF;
                    this.pressedOverlayColor = 0x00000000;
                    break;
                case ACCENT_KEY:
                    this.fillTopColor = withAlpha(accentColor, 0x68);
                    this.fillBottomColor = withAlpha(accentColor, 0x4A);
                    this.rimColor = 0xBDFFFFFF;
                    this.sheenColor = 0x36FFFFFF;
                    this.pressedOverlayColor = 0x26000000;
                    break;
                case KEY:
                default:
                    this.fillTopColor = 0xA6FFFFFF;
                    this.fillBottomColor = 0x7CEEF3FA;
                    this.rimColor = 0xC2FFFFFF;
                    this.sheenColor = 0x38FFFFFF;
                    this.pressedOverlayColor = 0x1F000000;
                    break;
            }
        }

        this.rimPaint.setStyle(Paint.Style.STROKE);
        this.rimPaint.setStrokeWidth(this.strokeWidthPx);
        this.rimPaint.setColor(this.rimColor);

        this.sheenPaint.setStyle(Paint.Style.FILL);
        this.sheenPaint.setColor(this.sheenColor);

        this.pressedPaint.setStyle(Paint.Style.FILL);
        this.pressedPaint.setColor(this.pressedOverlayColor);
    }

    public SurfaceKind getKind() {
        return kind;
    }

    public boolean isDark() {
        return dark;
    }

    public float getCornerRadiusPx() {
        return cornerRadiusPx;
    }

    public int getFillTopColor() {
        return fillTopColor;
    }

    public int getFillBottomColor() {
        return fillBottomColor;
    }

    public int getRimColor() {
        return rimColor;
    }

    @Override
    public boolean isStateful() {
        return kind == SurfaceKind.KEY || kind == SurfaceKind.ACCENT_KEY;
    }

    @Override
    protected boolean onStateChange(@NonNull int[] state) {
        if (!isStateful()) {
            return false;
        }
        boolean nowPressed = false;
        for (int s : state) {
            if (s == android.R.attr.state_pressed || s == android.R.attr.state_activated) {
                nowPressed = true;
                break;
            }
        }
        if (nowPressed != pressed) {
            pressed = nowPressed;
            invalidateSelf();
            return true;
        }
        return false;
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        lastGradientHeight = -1;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) {
            return;
        }

        rectF.set(b);
        int h = b.height();
        if (lastGradientHeight != h) {
            lastGradientHeight = h;
            fillPaint.setShader(new LinearGradient(
                    0f, b.top, 0f, b.bottom,
                    fillTopColor, fillBottomColor,
                    Shader.TileMode.CLAMP));
        }

        canvas.drawRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, fillPaint);

        if (pressed && pressedOverlayColor != 0) {
            canvas.drawRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, pressedPaint);
        }

        // Subtle upper specular sheen on larger surfaces for beveled glass depth.
        if (h >= 8) {
            float halfStroke = strokeWidthPx * 0.5f;
            rimRectF.set(
                    b.left + halfStroke,
                    b.top + halfStroke,
                    b.right - halfStroke,
                    b.bottom - halfStroke);
            float insetHeight = Math.min(b.height() * 0.42f, cornerRadiusPx * 1.4f + 6f);
            float sheenRadius = Math.max(0f, cornerRadiusPx - halfStroke);
            int save = canvas.save();
            canvas.clipRect(b.left, b.top, b.right, b.top + insetHeight);
            canvas.drawRoundRect(rimRectF, sheenRadius, sheenRadius, sheenPaint);
            canvas.restoreToCount(save);

            canvas.drawRoundRect(rimRectF, sheenRadius, sheenRadius, rimPaint);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        sheenPaint.setAlpha(alpha);
        rimPaint.setAlpha(alpha);
        pressedPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }
}
