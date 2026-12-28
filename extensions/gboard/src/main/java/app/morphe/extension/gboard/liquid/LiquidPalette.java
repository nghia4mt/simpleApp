package app.morphe.extension.gboard.liquid;

import androidx.annotation.NonNull;

/**
 * Contrast-verified surface and foreground color palette for Gboard's Liquid theme.
 * <p>
 * Uses WCAG 2.2 contrast thresholds (4.5:1 normal text, 3.0:1 non-text UI boundaries/icons) as
 * a design baseline for both HONOR MagicOS hardware glass tints and the near-opaque fallback
 * surfaces used when blur is unavailable or disabled.
 */
public final class LiquidPalette {

    public static final double BASELINE_TEXT_CONTRAST = 4.5;
    public static final double BASELINE_NON_TEXT_CONTRAST = 3.0;

    private static final int ACCENT_DARK_BASE = 0xFF114EB5;
    private static final int ACCENT_DARK_BOTTOM_BASE = 0xFF0C3E94;
    private static final int ACCENT_LIGHT_BASE = 0xFF0B57D0;
    private static final int ACCENT_LIGHT_BOTTOM_BASE = 0xFF0946AB;

    private LiquidPalette() {}

    public static int primaryForegroundColor(boolean dark) {
        return dark ? 0xFFF8FAFC : 0xFF111827;
    }

    public static int secondaryForegroundColor(boolean dark) {
        return dark ? 0xFFCBD5E1 : 0xFF374151;
    }

    public static int modifierForegroundColor(boolean dark) {
        return dark ? 0xFFE2E8F0 : 0xFF111827;
    }

    public static int accentForegroundColor(boolean dark) {
        return 0xFFFFFFFF;
    }

    public static int popupForegroundColor(boolean dark) {
        return dark ? 0xFFF8FAFC : 0xFF111827;
    }

    public static int popupSecondaryForegroundColor(boolean dark) {
        return dark ? 0xFFCBD5E1 : 0xFF374151;
    }

    public static int foregroundForSurface(
            @NonNull LiquidGlassDrawable.SurfaceKind kind,
            boolean dark,
            boolean secondary) {
        switch (kind) {
            case ACCENT_KEY:
                return accentForegroundColor(dark);
            case MODIFIER_KEY:
                return secondary ? secondaryForegroundColor(dark) : modifierForegroundColor(dark);
            case POPUP:
                return secondary ? popupSecondaryForegroundColor(dark) : popupForegroundColor(dark);
            case BODY:
            case KEY:
            default:
                return secondary ? secondaryForegroundColor(dark) : primaryForegroundColor(dark);
        }
    }

    public static int accentBaseColor(boolean dark) {
        return dark ? ACCENT_DARK_BASE : ACCENT_LIGHT_BASE;
    }

    /**
     * Ensures an accent color maintains >= {@value #BASELINE_TEXT_CONTRAST} contrast against
     * crisp white {@code #FFFFFF} action icons and labels, falling back to the verified Liquid
     * accent blue when an external/system tint is too bright or low-contrast.
     */
    public static int resolveAccessibleAccent(int candidateColor, boolean dark) {
        int opaque = 0xFF000000 | (candidateColor & 0x00FFFFFF);
        if (contrastRatio(0xFFFFFFFF, opaque) >= 4.8) {
            return opaque;
        }
        return accentBaseColor(dark);
    }

    public static int fallbackFillTop(@NonNull LiquidGlassDrawable.SurfaceKind kind, boolean dark, int accentColor) {
        if (dark) {
            switch (kind) {
                case BODY:
                    return 0xF2151922;
                case POPUP:
                    return 0xFA262C38;
                case ACCENT_KEY:
                    return withAlpha(resolveAccessibleAccent(accentColor, true), 0xF5);
                case MODIFIER_KEY:
                    return 0xF21F2430;
                case KEY:
                default:
                    return 0xF22D3442;
            }
        }
        switch (kind) {
            case BODY:
                return 0xF2EAF0F8;
            case POPUP:
                return 0xFAFFFFFF;
            case ACCENT_KEY:
                return withAlpha(resolveAccessibleAccent(accentColor, false), 0xF5);
            case MODIFIER_KEY:
                return 0xF5D5E0EE;
            case KEY:
            default:
                return 0xFCFFFFFF;
        }
    }

    public static int fallbackFillBottom(@NonNull LiquidGlassDrawable.SurfaceKind kind, boolean dark, int accentColor) {
        if (dark) {
            switch (kind) {
                case BODY:
                    return 0xF50E1118;
                case POPUP:
                    return 0xFA1D222C;
                case ACCENT_KEY:
                    int top = resolveAccessibleAccent(accentColor, true);
                    int bottom = top == ACCENT_DARK_BASE ? ACCENT_DARK_BOTTOM_BASE : darkenColor(top, 0.84f);
                    return withAlpha(bottom, 0xF2);
                case MODIFIER_KEY:
                    return 0xF2191E28;
                case KEY:
                default:
                    return 0xF2242A36;
            }
        }
        switch (kind) {
            case BODY:
                return 0xF5DFE7F3;
            case POPUP:
                return 0xF5EFF4FB;
            case ACCENT_KEY:
                int top = resolveAccessibleAccent(accentColor, false);
                int bottom = top == ACCENT_LIGHT_BASE ? ACCENT_LIGHT_BOTTOM_BASE : darkenColor(top, 0.84f);
                return withAlpha(bottom, 0xF2);
            case MODIFIER_KEY:
                return 0xF5C8D5E7;
            case KEY:
            default:
                return 0xF7F5F8FD;
        }
    }

    public static int fallbackRimColor(@NonNull LiquidGlassDrawable.SurfaceKind kind, boolean dark) {
        if (dark) {
            switch (kind) {
                case BODY:
                    return 0x66FFFFFF;
                case POPUP:
                    return 0x7AFFFFFF;
                case ACCENT_KEY:
                    return 0x80FFFFFF;
                case MODIFIER_KEY:
                    return 0x52FFFFFF;
                case KEY:
                default:
                    return 0x66FFFFFF;
            }
        }
        switch (kind) {
            case BODY:
                return 0xFFFFFFFF;
            case POPUP:
                return 0xCC5B6B82;
            case ACCENT_KEY:
                return 0xB8FFFFFF;
            case MODIFIER_KEY:
                return 0xCC5B6B82;
            case KEY:
            default:
                return 0xCC64748B;
        }
    }

    public static int fallbackSheenColor(@NonNull LiquidGlassDrawable.SurfaceKind kind, boolean dark) {
        if (dark) {
            switch (kind) {
                case BODY:
                    return 0x0FFFFFFF;
                case POPUP:
                    return 0x12FFFFFF;
                case ACCENT_KEY:
                    return 0x14FFFFFF;
                case MODIFIER_KEY:
                    return 0x0CFFFFFF;
                case KEY:
                default:
                    return 0x10FFFFFF;
            }
        }
        switch (kind) {
            case BODY:
                return 0x18FFFFFF;
            case POPUP:
                return 0x14FFFFFF;
            case ACCENT_KEY:
                return 0x16FFFFFF;
            case MODIFIER_KEY:
                return 0x10FFFFFF;
            case KEY:
            default:
                return 0x12FFFFFF;
        }
    }

    public static int fallbackPressedOverlayColor(@NonNull LiquidGlassDrawable.SurfaceKind kind, boolean dark) {
        if (dark) {
            switch (kind) {
                case ACCENT_KEY:
                    return 0x24FFFFFF;
                case MODIFIER_KEY:
                case KEY:
                    return 0x33FFFFFF;
                case BODY:
                case POPUP:
                default:
                    return 0x00000000;
            }
        }
        switch (kind) {
            case ACCENT_KEY:
                return 0x26000000;
            case MODIFIER_KEY:
            case KEY:
                return 0x240F172A;
            case BODY:
            case POPUP:
            default:
                return 0x00000000;
        }
    }

    public static int honorMaskColor(@NonNull LiquidGlassDrawable.SurfaceKind kind, boolean dark, int accentColor) {
        if (dark) {
            switch (kind) {
                case BODY:
                    return 0xB8141821;
                case POPUP:
                    return 0xEC1F2532;
                case ACCENT_KEY:
                    return withAlpha(resolveAccessibleAccent(accentColor, true), 0xEE);
                case MODIFIER_KEY:
                    return 0xA61E2430;
                case KEY:
                default:
                    return 0x992B3240;
            }
        }
        switch (kind) {
            case BODY:
                return 0xBEE8EEF7;
            case POPUP:
                return 0xF0FFFFFF;
            case ACCENT_KEY:
                return withAlpha(resolveAccessibleAccent(accentColor, false), 0xEE);
            case MODIFIER_KEY:
                return 0xB8D5E0EE;
            case KEY:
            default:
                return 0xB8FFFFFF;
        }
    }

    public static int[] honorBlurOverlayColors(@NonNull LiquidGlassDrawable.SurfaceKind kind, boolean dark) {
        if (dark) {
            switch (kind) {
                case KEY:
                    return new int[]{0x992B3240, 0x264D5566};
                case MODIFIER_KEY:
                    return new int[]{0xA61E2430, 0x243D4452};
                case BODY:
                case POPUP:
                default:
                    return new int[]{0xB8141821, 0x383E4452};
            }
        }
        switch (kind) {
            case KEY:
                return new int[]{0xB8FFFFFF, 0x40F4F7FC};
            case MODIFIER_KEY:
                return new int[]{0xB8D5E0EE, 0x36E8EFF8};
            case BODY:
            case POPUP:
            default:
                return new int[]{0xBEE8EEF7, 0x44FFFFFF};
        }
    }

    public static float honorBlurRadius(@NonNull LiquidGlassDrawable.SurfaceKind kind) {
        switch (kind) {
            case BODY:
                return 30f;
            case POPUP:
                return 36f;
            case MODIFIER_KEY:
            case ACCENT_KEY:
                return 6f;
            case KEY:
            default:
                return 8f;
        }
    }

    public static float honorRefraction(@NonNull LiquidGlassDrawable.SurfaceKind kind) {
        return kind == LiquidGlassDrawable.SurfaceKind.BODY ? 0.10f : 0.08f;
    }

    public static float honorDispersion(@NonNull LiquidGlassDrawable.SurfaceKind kind) {
        return kind == LiquidGlassDrawable.SurfaceKind.BODY ? 0.04f : 0.02f;
    }

    public static int honorEdgeColor(@NonNull LiquidGlassDrawable.SurfaceKind kind, boolean dark) {
        if (dark) {
            return kind == LiquidGlassDrawable.SurfaceKind.ACCENT_KEY ? 0x66FFFFFF
                    : kind == LiquidGlassDrawable.SurfaceKind.POPUP ? 0x52FFFFFF
                    : 0x44FFFFFF;
        }
        switch (kind) {
            case ACCENT_KEY:
                return 0x99FFFFFF;
            case POPUP:
                return 0xA8B8C7DC;
            case MODIFIER_KEY:
                return 0x88B4C3D6;
            case KEY:
                return 0x94C4D0E0;
            case BODY:
            default:
                return 0x88FFFFFF;
        }
    }

    public static float honorEdgeThickness(@NonNull LiquidGlassDrawable.SurfaceKind kind) {
        switch (kind) {
            case BODY:
                return 1.2f;
            case POPUP:
                return 1.0f;
            case ACCENT_KEY:
                return 0.9f;
            case MODIFIER_KEY:
            case KEY:
            default:
                return 0.85f;
        }
    }

    /** Porter-Duff {@code SRC_OVER} compositing of {@code fgArgb} over an opaque {@code bgOpaque}. */
    public static int compositeOver(int fgArgb, int bgOpaque) {
        int a = (fgArgb >>> 24) & 0xFF;
        if (a == 0xFF) {
            return fgArgb;
        }
        if (a == 0) {
            return 0xFF000000 | (bgOpaque & 0x00FFFFFF);
        }
        float alpha = a / 255f;
        float inv = 1f - alpha;
        int r = Math.round(((fgArgb >>> 16) & 0xFF) * alpha + ((bgOpaque >>> 16) & 0xFF) * inv);
        int g = Math.round(((fgArgb >>> 8) & 0xFF) * alpha + ((bgOpaque >>> 8) & 0xFF) * inv);
        int b = Math.round((fgArgb & 0xFF) * alpha + (bgOpaque & 0xFF) * inv);
        return 0xFF000000
                | (clampByte(r) << 16)
                | (clampByte(g) << 8)
                | clampByte(b);
    }

    /** Computes WCAG 2.2 relative luminance for an sRGB color (ignoring alpha). */
    public static double relativeLuminance(int srgb) {
        double r = linearizeChannel((srgb >>> 16) & 0xFF);
        double g = linearizeChannel((srgb >>> 8) & 0xFF);
        double b = linearizeChannel(srgb & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    /** Computes WCAG 2.2 contrast ratio between two opaque colors (composited if needed). */
    public static double contrastRatio(int colorA, int colorB) {
        double lumA = relativeLuminance(colorA);
        double lumB = relativeLuminance(colorB);
        double lighter = Math.max(lumA, lumB);
        double darker = Math.min(lumA, lumB);
        return (lighter + 0.05) / (darker + 0.05);
    }

    /**
     * Computes minimum contrast ratio of {@code fgArgb} over a key/popup {@code surfaceArgb}
     * stacked onto {@code bodySurfaceArgb} over worst-case black ({@code #000000}) and white
     * ({@code #FFFFFF}) underlying app backdrops with blur disabled.
     */
    public static double worstCaseContrastRatio(int fgArgb, int surfaceArgb, int bodySurfaceArgb) {
        int[] backdrops = new int[]{0xFF000000, 0xFFFFFFFF};
        double minRatio = Double.POSITIVE_INFINITY;
        for (int backdrop : backdrops) {
            int bodyComp = compositeOver(bodySurfaceArgb, backdrop);
            int surfaceComp = compositeOver(surfaceArgb, bodyComp);
            int fgComp = compositeOver(fgArgb, surfaceComp);
            double ratio = contrastRatio(fgComp, surfaceComp);
            if (ratio < minRatio) {
                minRatio = ratio;
            }
        }
        return minRatio;
    }

    private static double linearizeChannel(int channel) {
        double c = channel / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static int darkenColor(int opaqueColor, float factor) {
        int r = Math.round(((opaqueColor >>> 16) & 0xFF) * factor);
        int g = Math.round(((opaqueColor >>> 8) & 0xFF) * factor);
        int b = Math.round((opaqueColor & 0xFF) * factor);
        return 0xFF000000 | (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
    }

    private static int clampByte(int value) {
        return Math.max(0, Math.min(255, value));
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }
}
