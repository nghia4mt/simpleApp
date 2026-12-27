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
    private int insetLeftPx;
    private int insetTopPx;
    private int insetRightPx;
    private int insetBottomPx;
    private boolean pillShape;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pressedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rectF = new RectF();
    private final RectF rimRectF = new RectF();

    private int lastGradientTop = Integer.MIN_VALUE;
    private int lastGradientBottom = Integer.MIN_VALUE;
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
                    this.fillTopColor = withAlpha(accentColor, 0xCC);
                    this.fillBottomColor = withAlpha(accentColor, 0xA8);
                    this.rimColor = 0x7AFFFFFF;
                    this.sheenColor = 0x2EFFFFFF;
                    this.pressedOverlayColor = 0x33FFFFFF;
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
                    this.fillTopColor = withAlpha(accentColor, 0xD9);
                    this.fillBottomColor = withAlpha(accentColor, 0xBA);
                    this.rimColor = 0xCCFFFFFF;
                    this.sheenColor = 0x3DFFFFFF;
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

    public boolean isPillShape() {
        return pillShape;
    }

    public int getInsetLeftPx() {
        return insetLeftPx;
    }

    public int getInsetTopPx() {
        return insetTopPx;
    }

    public int getInsetRightPx() {
        return insetRightPx;
    }

    public int getInsetBottomPx() {
        return insetBottomPx;
    }

    public void setInsets(int leftPx, int topPx, int rightPx, int bottomPx) {
        int l = Math.max(0, leftPx);
        int t = Math.max(0, topPx);
        int r = Math.max(0, rightPx);
        int b = Math.max(0, bottomPx);
        if (l != insetLeftPx || t != insetTopPx || r != insetRightPx || b != insetBottomPx) {
            insetLeftPx = l;
            insetTopPx = t;
            insetRightPx = r;
            insetBottomPx = b;
            lastGradientTop = Integer.MIN_VALUE;
            lastGradientBottom = Integer.MIN_VALUE;
            invalidateSelf();
        }
    }

    public void setPillShape(boolean pill) {
        if (pillShape != pill) {
            pillShape = pill;
            invalidateSelf();
        }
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
        lastGradientTop = Integer.MIN_VALUE;
        lastGradientBottom = Integer.MIN_VALUE;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) {
            return;
        }

        float left = b.left + insetLeftPx;
        float top = b.top + insetTopPx;
        float right = b.right - insetRightPx;
        float bottom = b.bottom - insetBottomPx;
        if (right <= left || bottom <= top) {
            rectF.set(b);
        } else {
            rectF.set(left, top, right, bottom);
        }

        float h = rectF.height();
        float halfStroke = strokeWidthPx * 0.5f;
        int topKey = Math.round(rectF.top);
        int bottomKey = Math.round(rectF.bottom);
        if (lastGradientTop != topKey || lastGradientBottom != bottomKey) {
            lastGradientTop = topKey;
            lastGradientBottom = bottomKey;
            fillPaint.setShader(new LinearGradient(
                    0f, rectF.top, 0f, rectF.bottom,
                    fillTopColor, fillBottomColor,
                    Shader.TileMode.CLAMP));
            if (sheenColor != 0 && h >= 8f) {
                float sheenTop = rectF.top + halfStroke;
                float effectiveRadiusForSheen = pillShape
                        ? Math.min(rectF.width(), h) * 0.5f
                        : Math.min(cornerRadiusPx, Math.min(rectF.width(), h) * 0.5f);
                float sheenHeight = Math.min(h * 0.48f, effectiveRadiusForSheen * 1.6f + 8f);
                sheenPaint.setShader(new LinearGradient(
                        0f, sheenTop, 0f, sheenTop + sheenHeight,
                        sheenColor, 0x00FFFFFF,
                        Shader.TileMode.CLAMP));
            } else {
                sheenPaint.setShader(null);
            }
        }

        float effectiveRadius = pillShape
                ? Math.min(rectF.width(), rectF.height()) * 0.5f
                : Math.min(cornerRadiusPx, Math.min(rectF.width(), rectF.height()) * 0.5f);

        canvas.drawRoundRect(rectF, effectiveRadius, effectiveRadius, fillPaint);

        if (pressed && pressedOverlayColor != 0) {
            canvas.drawRoundRect(rectF, effectiveRadius, effectiveRadius, pressedPaint);
        }

        // Subtle upper specular sheen fading smoothly to transparent to avoid hard horizontal seams.
        if (h >= 8f) {
            rimRectF.set(
                    rectF.left + halfStroke,
                    rectF.top + halfStroke,
                    rectF.right - halfStroke,
                    rectF.bottom - halfStroke);
            float sheenRadius = Math.max(0f, effectiveRadius - halfStroke);
            if (sheenColor != 0) {
                canvas.drawRoundRect(rimRectF, sheenRadius, sheenRadius, sheenPaint);
            }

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
