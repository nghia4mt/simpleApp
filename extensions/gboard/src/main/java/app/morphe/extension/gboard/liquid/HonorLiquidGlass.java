package app.morphe.extension.gboard.liquid;

import android.graphics.BlendMode;
import android.graphics.RectF;
import android.os.Build;
import android.view.SurfaceControl;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Pure-reflection bridge for Honor MagicOS {@code HnLiquidGlassMaterial}.
 * <p>
 * Resolves all {@code com.hihonor.android.graphics.material.*} symbols lazily once and fails
 * safely to {@code false} on non-Honor devices or incompatible firmware without ever risking
 * {@link ClassNotFoundException} or {@link NoSuchMethodError}.
 */
public final class HonorLiquidGlass {

    private static final String CLS_MANAGER = "com.hihonor.android.graphics.material.HnMaterialManager";
    private static final String CLS_LIQUID = "com.hihonor.android.graphics.material.HnLiquidGlassMaterial";
    private static final String CLS_MATERIAL = "com.hihonor.android.graphics.material.HnMaterial";
    private static final String CLS_OPT = "com.hihonor.android.graphics.material.HnMaterialOpt";
    private static final String CLS_BLUR = "com.hihonor.android.graphics.material.atomiceffect.BlurParamEx";
    private static final String CLS_GLASS = "com.hihonor.android.graphics.material.atomiceffect.GlassParamEx";
    private static final String CLS_EDGE = "com.hihonor.android.graphics.material.atomiceffect.EdgeLightParamEx";
    private static final String CLS_SHAPE = "com.hihonor.android.graphics.material.atomiceffect.ShapeParamEx";
    private static final String CLS_SHAPE_ENUM = "com.hihonor.android.graphics.material.atomiceffect.ShapeParamEx$Shape";

    private static final class Bridge {
        final Constructor<?> liquidCtor;
        final Constructor<?> optCtor;
        final Constructor<?> blurCtor;
        final Constructor<?> glassCtor;
        final Constructor<?> edgeCtor;
        final Constructor<?> shapeRectCtor;
        final Constructor<?> shapeRadiusCtor;
        final Object g2RectShape;

        final Method setHnMaterial;
        @Nullable final Method getSurfaceControl;
        @Nullable final Method setWindowLiquidGlassEnable;

        final Method setBlurParamEx;
        final Method setGlassParamEx;
        final Method setShapeParamEx;
        final Method setEdgeLightParamEx;

        final Method optLayerBackdrop;
        final Method optClearBackground;

        final Method blurSetRadius;
        @Nullable final Method blurSetScale;
        @Nullable final Method blurSetSaturation;
        @Nullable final Method blurSetSigma;
        @Nullable final Method blurSetMode;
        @Nullable final Method blurSetMultiMaskColors;

        final Method glassSetMaskColor;
        final Method glassSetRefraction;
        final Method glassSetThickness;
        final Method glassSetDepth;
        final Method glassSetDispersion;

        final Method edgeSetAngle;
        final Method edgeSetThickness;
        final Method edgeSetColor;

        @Nullable final Method shapeSetEnableAA;

        Bridge() throws Exception {
            Class<?> managerCls = Class.forName(CLS_MANAGER);
            Class<?> liquidCls = Class.forName(CLS_LIQUID);
            Class<?> materialCls = Class.forName(CLS_MATERIAL);
            Class<?> optCls = Class.forName(CLS_OPT);
            Class<?> blurCls = Class.forName(CLS_BLUR);
            Class<?> glassCls = Class.forName(CLS_GLASS);
            Class<?> edgeCls = Class.forName(CLS_EDGE);
            Class<?> shapeCls = Class.forName(CLS_SHAPE);
            @SuppressWarnings({"unchecked", "rawtypes"})
            Class<? extends Enum> shapeEnumCls = (Class<? extends Enum>) Class.forName(CLS_SHAPE_ENUM);

            this.liquidCtor = liquidCls.getConstructor();
            this.optCtor = optCls.getConstructor();
            this.blurCtor = blurCls.getConstructor();
            this.glassCtor = glassCls.getConstructor();
            this.edgeCtor = edgeCls.getConstructor();
            this.shapeRectCtor = shapeCls.getConstructor(shapeEnumCls, float.class, RectF.class);
            this.shapeRadiusCtor = shapeCls.getConstructor(shapeEnumCls, float.class);
            @SuppressWarnings("unchecked")
            Object g2Rect = Enum.valueOf(shapeEnumCls, "G2Rect");
            this.g2RectShape = g2Rect;

            this.setHnMaterial = managerCls.getMethod("setHnMaterial", View.class, materialCls, optCls);
            this.getSurfaceControl = optionalMethod(managerCls, "getSurfaceControl", View.class);
            Method winMethod = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                winMethod = optionalMethod(managerCls, "setWindowLiquidGlassEnable",
                        SurfaceControl.class, boolean.class, liquidCls);
            }
            this.setWindowLiquidGlassEnable = winMethod;

            this.setBlurParamEx = materialCls.getMethod("setBlurParamEx", blurCls);
            this.setGlassParamEx = materialCls.getMethod("setGlassParamEx", glassCls);
            this.setShapeParamEx = materialCls.getMethod("setShapeParamEx", shapeCls);
            this.setEdgeLightParamEx = optionalMethod(materialCls, "setEdgeLightParamEx", edgeCls);

            this.optLayerBackdrop = optCls.getMethod("setLayerBackdrop", boolean.class);
            this.optClearBackground = optCls.getMethod("setClearBackground", boolean.class);

            this.blurSetRadius = blurCls.getMethod("setRadius", float.class);
            this.blurSetScale = optionalMethod(blurCls, "setScale", float.class);
            this.blurSetSaturation = optionalMethod(blurCls, "setSaturation", float.class);
            this.blurSetSigma = optionalMethod(blurCls, "setSigma", float.class);
            this.blurSetMode = optionalMethod(blurCls, "setBlurMode", int.class);
            Method multiMask = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                multiMask = optionalMethod(blurCls, "setMultiMaskColors", int[].class, BlendMode[].class);
            }
            this.blurSetMultiMaskColors = multiMask;

            this.glassSetMaskColor = glassCls.getMethod("setMaskColor", int.class);
            this.glassSetRefraction = glassCls.getMethod("setRefraction", float.class);
            this.glassSetThickness = glassCls.getMethod("setThickness", float.class);
            this.glassSetDepth = glassCls.getMethod("setDepth", float.class);
            this.glassSetDispersion = glassCls.getMethod("setDispersion", float.class);

            this.edgeSetAngle = optionalMethod(edgeCls, "setAngle", int.class);
            this.edgeSetThickness = optionalMethod(edgeCls, "setThickness", float.class);
            this.edgeSetColor = optionalMethod(edgeCls, "setColor", int.class);

            this.shapeSetEnableAA = optionalMethod(shapeCls, "setEnableAA", boolean.class);
        }

        @Nullable
        private static Method optionalMethod(Class<?> cls, String name, Class<?>... params) {
            try {
                return cls.getMethod(name, params);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    interface Backend {
        boolean applyWindowBlur(
                View anchorView,
                boolean dark,
                boolean popup,
                @Nullable RectF shapeBounds,
                float radiusPx);

        boolean clearWindowBlur(View anchorView);

        boolean applyViewGlass(
                View view,
                LiquidGlassDrawable.SurfaceKind kind,
                @Nullable RectF localBounds,
                float cornerRadiusPx,
                boolean dark,
                int accentColor);

        void clearViewGlass(View view);
    }

    @Nullable
    private static volatile Boolean sAvailable;
    @Nullable
    private static volatile Bridge sBridge;
    @Nullable
    private static volatile Backend sBackend;

    private HonorLiquidGlass() {}

    /**
     * Returns true when Honor MagicOS {@code HnLiquidGlassMaterial} and its dependencies are
     * present and link cleanly on this device. Cached after the first probe.
     */
    public static boolean isAvailable() {
        if (sBackend != null) {
            return true;
        }
        Boolean cached = sAvailable;
        if (cached != null) {
            return cached;
        }
        synchronized (HonorLiquidGlass.class) {
            if (sAvailable != null) {
                return sAvailable;
            }
            try {
                sBridge = new Bridge();
                sAvailable = Boolean.TRUE;
            } catch (Throwable ignored) {
                sBridge = null;
                sAvailable = Boolean.FALSE;
            }
            return sAvailable;
        }
    }

    static void resetForTest() {
        synchronized (HonorLiquidGlass.class) {
            sAvailable = null;
            sBridge = null;
            sBackend = null;
        }
    }

    static void setAvailableOverrideForTest(@Nullable Boolean override) {
        synchronized (HonorLiquidGlass.class) {
            sAvailable = override;
            if (!Boolean.TRUE.equals(override)) {
                sBridge = null;
                sBackend = null;
            }
        }
    }

    static void setBackendForTest(@Nullable Backend backend) {
        synchronized (HonorLiquidGlass.class) {
            sBackend = backend;
            sAvailable = backend != null ? Boolean.TRUE : null;
        }
    }

    /**
     * Applies window-level Honor liquid blur backdrop when supported by the firmware.
     * <p>
     * Refuses null or empty {@code shapeBounds} so a full-screen IME window can never be
     * covered with a blurred liquid-glass overlay.
     */
    public static boolean applyWindowBlur(
            @Nullable View anchorView,
            boolean dark,
            boolean popup,
            @Nullable RectF shapeBounds,
            float radiusPx) {
        if (anchorView == null || isEmptyRect(shapeBounds) || !isAvailable()) {
            return false;
        }
        Backend backend = sBackend;
        if (backend != null) {
            return backend.applyWindowBlur(anchorView, dark, popup, shapeBounds, radiusPx);
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false;
        }
        Bridge b = sBridge;
        if (b == null || b.getSurfaceControl == null || b.setWindowLiquidGlassEnable == null) {
            return false;
        }
        return applyWindowBlurApi29(b, anchorView, dark, popup, shapeBounds, radiusPx);
    }

    private static boolean isEmptyRect(@Nullable RectF rect) {
        return rect == null || rect.isEmpty() || rect.right <= rect.left || rect.bottom <= rect.top;
    }

    /**
     * Disables any previously enabled window-level Honor liquid glass on {@code anchorView}'s
     * window surface so no stale full-screen blur can remain over underlying apps.
     */
    public static boolean clearWindowBlur(@Nullable View anchorView) {
        if (anchorView == null || !isAvailable()) {
            return false;
        }
        Backend backend = sBackend;
        if (backend != null) {
            return backend.clearWindowBlur(anchorView);
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false;
        }
        Bridge b = sBridge;
        if (b == null || b.getSurfaceControl == null || b.setWindowLiquidGlassEnable == null) {
            return false;
        }
        return clearWindowBlurApi29(b, anchorView);
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static boolean clearWindowBlurApi29(Bridge b, View anchorView) {
        try {
            Object scObj = b.getSurfaceControl.invoke(null, anchorView);
            if (!(scObj instanceof SurfaceControl)) {
                return false;
            }
            SurfaceControl sc = (SurfaceControl) scObj;
            if (!sc.isValid()) {
                return false;
            }
            Object material = b.liquidCtor.newInstance();
            Object blur = b.blurCtor.newInstance();
            b.blurSetRadius.invoke(blur, 0f);
            b.setBlurParamEx.invoke(material, blur);
            b.setWindowLiquidGlassEnable.invoke(null, sc, false, material);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static boolean applyWindowBlurApi29(
            Bridge b,
            View anchorView,
            boolean dark,
            boolean popup,
            @Nullable RectF shapeBounds,
            float radiusPx) {
        try {
            Object scObj = b.getSurfaceControl.invoke(null, anchorView);
            if (!(scObj instanceof SurfaceControl)) {
                return false;
            }
            SurfaceControl sc = (SurfaceControl) scObj;
            if (!sc.isValid()) {
                return false;
            }
            Object material = b.liquidCtor.newInstance();
            Object blur = b.blurCtor.newInstance();
            b.blurSetRadius.invoke(blur, popup ? 48f : 28f);
            if (b.blurSetScale != null) {
                b.blurSetScale.invoke(blur, 0.25f);
            }
            if (b.blurSetMultiMaskColors != null && popup) {
                int[] colors = dark
                        ? new int[]{0xCC1A1D24, 0x404D4D4D}
                        : new int[]{0xDCF6F7F9, 0x50FCFCFC};
                BlendMode[] modes = dark
                        ? new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LUMINOSITY}
                        : new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LIGHTEN};
                b.blurSetMultiMaskColors.invoke(blur, colors, modes);
            }
            b.setBlurParamEx.invoke(material, blur);
            if (shapeBounds != null) {
                Object shape = b.shapeRectCtor.newInstance(b.g2RectShape, radiusPx, shapeBounds);
                if (b.shapeSetEnableAA != null) {
                    b.shapeSetEnableAA.invoke(shape, true);
                }
                b.setShapeParamEx.invoke(material, shape);
            }
            b.setWindowLiquidGlassEnable.invoke(null, sc, true, material);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Applies Honor {@code HnLiquidGlassMaterial} to a target view ({@code BODY}, {@code KEY},
     * {@code ACCENT_KEY}, or {@code POPUP}). Returns {@code false} if unavailable or rejected.
     */
    public static boolean applyViewGlass(
            @Nullable View view,
            LiquidGlassDrawable.SurfaceKind kind,
            @Nullable RectF localBounds,
            float cornerRadiusPx,
            boolean dark,
            int accentColor) {
        if (view == null || !isAvailable()) {
            return false;
        }
        Backend backend = sBackend;
        if (backend != null) {
            return backend.applyViewGlass(view, kind, localBounds, cornerRadiusPx, dark, accentColor);
        }
        Bridge b = sBridge;
        if (b == null) {
            return false;
        }
        try {
            Object shape = localBounds != null
                    ? b.shapeRectCtor.newInstance(b.g2RectShape, cornerRadiusPx, localBounds)
                    : b.shapeRadiusCtor.newInstance(b.g2RectShape, cornerRadiusPx);
            if (b.shapeSetEnableAA != null) {
                b.shapeSetEnableAA.invoke(shape, true);
            }

            Object blur = b.blurCtor.newInstance();
            float blurRadius;
            switch (kind) {
                case BODY:
                    blurRadius = 26f;
                    break;
                case POPUP:
                    blurRadius = 38f;
                    break;
                case ACCENT_KEY:
                case KEY:
                default:
                    blurRadius = 5f;
                    break;
            }
            b.blurSetRadius.invoke(blur, blurRadius);
            if (b.blurSetScale != null && (kind == LiquidGlassDrawable.SurfaceKind.BODY
                    || kind == LiquidGlassDrawable.SurfaceKind.POPUP)) {
                b.blurSetScale.invoke(blur, 0.25f);
            }
            if (b.blurSetSaturation != null) {
                b.blurSetSaturation.invoke(blur, dark ? 1.1f : 1.45f);
            }
            if (b.blurSetSigma != null) {
                b.blurSetSigma.invoke(blur, 2f);
            }
            if (b.blurSetMode != null) {
                b.blurSetMode.invoke(blur, 2);
            }
            if (b.blurSetMultiMaskColors != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                applyBlurTintApi29(b, blur, kind, dark);
            }

            Object glass = b.glassCtor.newInstance();
            int maskColor;
            if (kind == LiquidGlassDrawable.SurfaceKind.POPUP) {
                maskColor = dark ? 0xBC101318 : 0xCCF4F5F8;
            } else if (kind == LiquidGlassDrawable.SurfaceKind.ACCENT_KEY) {
                int alpha = dark ? 0xCC : 0xD9;
                maskColor = (alpha << 24) | (accentColor & 0x00FFFFFF);
            } else if (kind == LiquidGlassDrawable.SurfaceKind.KEY) {
                maskColor = dark ? 0x3AFFFFFF : 0x26FFFFFF;
            } else {
                maskColor = dark ? 0x7014161C : 0x3CFFFFFF;
            }
            float refractionBoost = (kind == LiquidGlassDrawable.SurfaceKind.BODY
                    || kind == LiquidGlassDrawable.SurfaceKind.POPUP) ? 0.35f : 1.0f;
            b.glassSetMaskColor.invoke(glass, maskColor);
            b.glassSetRefraction.invoke(glass, 0.30f * refractionBoost);
            b.glassSetThickness.invoke(glass, kind == LiquidGlassDrawable.SurfaceKind.BODY ? 0.60f : 0.54f);
            b.glassSetDepth.invoke(glass, 0.52f);
            b.glassSetDispersion.invoke(glass, 0.14f * refractionBoost);

            Object material = b.liquidCtor.newInstance();
            b.setShapeParamEx.invoke(material, shape);
            b.setBlurParamEx.invoke(material, blur);
            b.setGlassParamEx.invoke(material, glass);

            if (b.setEdgeLightParamEx != null && b.edgeSetAngle != null
                    && b.edgeSetThickness != null && b.edgeSetColor != null) {
                Object edge = b.edgeCtor.newInstance();
                b.edgeSetAngle.invoke(edge, 235);
                b.edgeSetThickness.invoke(edge, kind == LiquidGlassDrawable.SurfaceKind.BODY ? 1.5f : 1.0f);
                b.edgeSetColor.invoke(edge, dark ? 0x55FFFFFF : 0xB8FFFFFF);
                b.setEdgeLightParamEx.invoke(material, edge);
            }

            Object opt = b.optCtor.newInstance();
            b.optLayerBackdrop.invoke(opt, true);
            b.optClearBackground.invoke(opt, false);
            b.setHnMaterial.invoke(null, view, material, opt);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static void applyBlurTintApi29(
            Bridge b,
            Object blur,
            LiquidGlassDrawable.SurfaceKind kind,
            boolean dark) throws Exception {
        if (b.blurSetMultiMaskColors == null || kind == LiquidGlassDrawable.SurfaceKind.ACCENT_KEY) {
            return;
        }
        if (dark && kind == LiquidGlassDrawable.SurfaceKind.KEY) {
            b.blurSetMultiMaskColors.invoke(
                    blur,
                    new int[]{0x385A5F6B, 0x304D4D4D},
                    new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LUMINOSITY});
        } else if (dark) {
            b.blurSetMultiMaskColors.invoke(
                    blur,
                    new int[]{0x8014161C, 0x404D4D4D},
                    new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LUMINOSITY});
        } else {
            b.blurSetMultiMaskColors.invoke(
                    blur,
                    new int[]{0x96FFFFFF, 0x50FCFCFC},
                    new BlendMode[]{BlendMode.SRC_OVER, BlendMode.LIGHTEN});
        }
    }

    /** Clears any attached Honor liquid material from {@code view} safely. */
    public static void clearViewGlass(@Nullable View view) {
        if (view == null || !isAvailable()) {
            return;
        }
        Backend backend = sBackend;
        if (backend != null) {
            backend.clearViewGlass(view);
            return;
        }
        Bridge b = sBridge;
        if (b == null) {
            return;
        }
        try {
            b.setHnMaterial.invoke(null, view, null, null);
        } catch (Throwable ignored) {}
    }
}
