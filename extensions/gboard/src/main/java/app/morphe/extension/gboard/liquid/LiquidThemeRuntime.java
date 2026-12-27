package app.morphe.extension.gboard.liquid;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.util.Locale;

import app.morphe.extension.gboard.settings.GboardSettings;

/**
 * Runtime coordinator for Gboard's Honor MagicOS / universal translucent Liquid theme.
 * <p>
 * Leaves existing Text shortcuts hooks and settings untouched while dynamically styling
 * {@code InputView}, {@code SoftKeyView}, and popup surfaces when attached.
 */
@SuppressWarnings("unused")
public final class LiquidThemeRuntime {

    private static final int TAG_ROOT_HOOKED = 0x53414C01;
    private static final int TAG_WINDOW_DONE = 0x53414C02;
    private static final int TAG_STYLED = 0x53414C03;
    private static final int TAG_REFRESH_QUEUED = 0x53414C04;

    private static final String SOFT_KEY_CLASS_SUFFIX = ".SoftKeyView";

    private LiquidThemeRuntime() {}

    /**
     * Compile-time marker rewritten to {@code return true} by {@code LiquidThemePatch}.
     * Keeps the Liquid theme toggle hidden in {@code GboardSettingsUi} if only Text shortcuts
     * was bundled.
     */
    public static boolean isPatchActive() {
        return false;
    }

    /** Returns true when the Liquid theme patch is active and enabled in Gboard settings. */
    public static boolean isEnabled(@Nullable Context context) {
        return isPatchActive() && GboardSettings.isLiquidThemeEnabled(context);
    }

    /** Called when {@code InputView.onAttachedToWindow()} runs. */
    public static void onInputViewAttached(@Nullable final View root) {
        if (root == null) {
            return;
        }
        try {
            Context ctx = root.getContext();
            if (!GboardSettings.isLiquidThemeEnabled(ctx)) {
                clearRootGlass(root);
                return;
            }
            applyToRoot(root);
            if (root.getTag(TAG_ROOT_HOOKED) == null) {
                root.setTag(TAG_ROOT_HOOKED, Boolean.TRUE);
                root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        try {
                            if (!root.isAttachedToWindow()) {
                                return;
                            }
                            if (!GboardSettings.isLiquidThemeEnabled(root.getContext())) {
                                clearRootGlass(root);
                                return;
                            }
                            applyToRoot(root);
                        } catch (Throwable ignored) {}
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    /** Called when {@code SoftKeyView.onAttachedToWindow()} runs. */
    public static void onKeyAttached(@Nullable final View keyView) {
        if (keyView == null) {
            return;
        }
        try {
            Context ctx = keyView.getContext();
            if (!GboardSettings.isLiquidThemeEnabled(ctx)) {
                return;
            }
            applyToKey(keyView);
        } catch (Throwable ignored) {}
    }

    /**
     * Called at the entry of {@code SoftKeyView.setBackgroundDrawable(Drawable)}.
     * Refuses Gboard stock opaque fills once a key wears Liquid glass, so theme refreshes do not
     * clobber the glass surface.
     */
    public static boolean shouldSwallowKeyBackground(@Nullable final View keyView, @Nullable Drawable incoming) {
        if (keyView == null || incoming instanceof LiquidGlassDrawable) {
            return false;
        }
        try {
            if (!GboardSettings.isLiquidThemeEnabled(keyView.getContext())) {
                return false;
            }
            if (keyView.getTag(TAG_STYLED) == null && !(keyView.getBackground() instanceof LiquidGlassDrawable)) {
                return false;
            }
            if (HonorLiquidGlass.isAvailable()) {
                scheduleKeyRefresh(keyView);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Called when a keyboard key/action popup view attaches to its window. */
    public static void onPopupAttached(@Nullable final View popupView) {
        if (popupView == null) {
            return;
        }
        try {
            Context ctx = popupView.getContext();
            if (!GboardSettings.isLiquidThemeEnabled(ctx)) {
                return;
            }
            applyPopupStyle(popupView);
        } catch (Throwable ignored) {}
    }

    /** Returns true if the active configuration uses night mode. */
    public static boolean isDarkMode(@Nullable Context context) {
        if (context == null || context.getResources() == null) {
            return false;
        }
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Resolves Material You accent on Android 12+ or a clean default blue accent on older OS builds. */
    public static int resolveAccentColor(@Nullable Context context, boolean dark) {
        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return resolveAccentColorApi31(context, dark);
            } catch (Throwable ignored) {}
        }
        return dark ? 0xFF4C8DF6 : 0xFF1A73E8;
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static int resolveAccentColorApi31(Context context, boolean dark) {
        return context.getColor(dark
                ? android.R.color.system_accent1_300
                : android.R.color.system_accent1_500);
    }

    static LiquidGlassDrawable createSurfaceDrawable(
            @Nullable Context context,
            LiquidGlassDrawable.SurfaceKind kind,
            boolean dark) {
        float cornerDp = kind == LiquidGlassDrawable.SurfaceKind.BODY ? 20f
                : kind == LiquidGlassDrawable.SurfaceKind.POPUP ? 14f
                : kind == LiquidGlassDrawable.SurfaceKind.ACCENT_KEY ? 16f : 10f;
        float radiusPx = dpToPx(context, cornerDp);
        float strokePx = Math.max(1f, dpToPx(context, 1f));
        int accent = resolveAccentColor(context, dark);
        return new LiquidGlassDrawable(kind, dark, radiusPx, strokePx, accent);
    }

    private static void applyToRoot(View root) {
        Context ctx = root.getContext();
        boolean dark = isDarkMode(ctx);
        int accent = resolveAccentColor(ctx, dark);
        makeWindowTranslucent(root);

        int w = root.getWidth();
        int h = root.getHeight();
        float bodyRadius = dpToPx(ctx, 20f);
        RectF bounds = (w > 0 && h > 0) ? new RectF(0f, 0f, w, h) : null;

        stripOpaqueContainerBackgrounds(root);

        if (HonorLiquidGlass.isAvailable()) {
            HonorLiquidGlass.applyWindowBlur(root, dark, false, bounds, bodyRadius);
            boolean applied = HonorLiquidGlass.applyViewGlass(
                    root, LiquidGlassDrawable.SurfaceKind.BODY, bounds, bodyRadius, dark, accent);
            if (applied) {
                root.setBackground(null);
            } else {
                applyFallbackDrawable(root, LiquidGlassDrawable.SurfaceKind.BODY, dark);
            }
        } else {
            applyFallbackDrawable(root, LiquidGlassDrawable.SurfaceKind.BODY, dark);
        }
        root.setTag(TAG_STYLED, Boolean.TRUE);

        styleKeyChildren(root, dark, accent);
    }

    private static void applyToKey(View keyView) {
        Context ctx = keyView.getContext();
        boolean dark = isDarkMode(ctx);
        int accent = resolveAccentColor(ctx, dark);
        applyKeyGlass(keyView, dark, accent);
    }

    private static void applyKeyGlass(View keyView, boolean dark, int accent) {
        Context ctx = keyView.getContext();
        boolean isAccent = isAccentKey(keyView);
        LiquidGlassDrawable.SurfaceKind kind = isAccent
                ? LiquidGlassDrawable.SurfaceKind.ACCENT_KEY
                : LiquidGlassDrawable.SurfaceKind.KEY;

        int w = keyView.getWidth();
        int h = keyView.getHeight();
        float radiusPx = dpToPx(ctx, isAccent ? 16f : 10f);
        RectF bounds = (w > 0 && h > 0) ? new RectF(0f, 0f, w, h) : null;

        keyView.setTag(TAG_STYLED, Boolean.TRUE);
        if (HonorLiquidGlass.isAvailable() && bounds != null) {
            boolean applied = HonorLiquidGlass.applyViewGlass(keyView, kind, bounds, radiusPx, dark, accent);
            if (applied) {
                keyView.setBackground(null);
                return;
            }
        }
        applyFallbackDrawable(keyView, kind, dark);
        keyView.setElevation(dpToPx(ctx, 1.5f));
    }

    private static void applyPopupStyle(View popupView) {
        Context ctx = popupView.getContext();
        boolean dark = isDarkMode(ctx);
        int accent = resolveAccentColor(ctx, dark);
        float radiusPx = dpToPx(ctx, 14f);
        int w = popupView.getWidth();
        int h = popupView.getHeight();
        RectF bounds = (w > 0 && h > 0) ? new RectF(0f, 0f, w, h) : null;

        popupView.setTag(TAG_STYLED, Boolean.TRUE);
        if (HonorLiquidGlass.isAvailable()) {
            HonorLiquidGlass.applyWindowBlur(popupView, dark, true, bounds, radiusPx);
            if (HonorLiquidGlass.applyViewGlass(
                    popupView, LiquidGlassDrawable.SurfaceKind.POPUP, bounds, radiusPx, dark, accent)) {
                popupView.setBackground(null);
                return;
            }
        }
        applyFallbackDrawable(popupView, LiquidGlassDrawable.SurfaceKind.POPUP, dark);
        popupView.setElevation(dpToPx(ctx, 6f));
    }

    private static void applyFallbackDrawable(View view, LiquidGlassDrawable.SurfaceKind kind, boolean dark) {
        Drawable existing = view.getBackground();
        if (existing instanceof LiquidGlassDrawable) {
            LiquidGlassDrawable current = (LiquidGlassDrawable) existing;
            if (current.getKind() == kind && current.isDark() == dark) {
                return;
            }
        }
        view.setBackground(createSurfaceDrawable(view.getContext(), kind, dark));
    }

    private static void styleKeyChildren(View view, boolean dark, int accent) {
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            if (isSoftKeyView(child)) {
                applyKeyGlass(child, dark, accent);
            } else if (child instanceof ViewGroup) {
                styleKeyChildren(child, dark, accent);
            }
        }
    }

    private static void stripOpaqueContainerBackgrounds(View view) {
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || isSoftKeyView(child)) {
                continue;
            }
            Drawable bg = child.getBackground();
            if (bg != null && !(bg instanceof LiquidGlassDrawable)) {
                child.setBackground(null);
            }
            if (child instanceof ViewGroup) {
                stripOpaqueContainerBackgrounds(child);
            }
        }
    }

    private static void clearRootGlass(View root) {
        HonorLiquidGlass.clearViewGlass(root);
        if (root.getBackground() instanceof LiquidGlassDrawable) {
            root.setBackground(null);
        }
        root.setTag(TAG_STYLED, null);
        if (root instanceof ViewGroup) {
            clearKeyTags((ViewGroup) root);
        }
    }

    private static void clearKeyTags(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            if (child.getTag(TAG_STYLED) != null) {
                HonorLiquidGlass.clearViewGlass(child);
                if (child.getBackground() instanceof LiquidGlassDrawable) {
                    child.setBackground(null);
                }
                child.setTag(TAG_STYLED, null);
            }
            if (child instanceof ViewGroup) {
                clearKeyTags((ViewGroup) child);
            }
        }
    }

    private static void scheduleKeyRefresh(final View keyView) {
        if (keyView.getTag(TAG_REFRESH_QUEUED) != null) {
            return;
        }
        keyView.setTag(TAG_REFRESH_QUEUED, Boolean.TRUE);
        final ViewTreeObserver vto = keyView.getViewTreeObserver();
        vto.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                try {
                    ViewTreeObserver active = vto.isAlive() ? vto : keyView.getViewTreeObserver();
                    active.removeOnPreDrawListener(this);
                } catch (Throwable ignored) {}
                keyView.setTag(TAG_REFRESH_QUEUED, null);
                try {
                    if (GboardSettings.isLiquidThemeEnabled(keyView.getContext())) {
                        applyToKey(keyView);
                    }
                } catch (Throwable ignored) {}
                return true;
            }
        });
        keyView.invalidate();
    }

    private static boolean isSoftKeyView(View view) {
        return view.getClass().getName().endsWith(SOFT_KEY_CLASS_SUFFIX);
    }

    private static boolean isAccentKey(View keyView) {
        CharSequence desc = keyView.getContentDescription();
        if (desc != null) {
            String lower = desc.toString().toLowerCase(Locale.ROOT);
            if (lower.equals("enter") || lower.equals("done") || lower.equals("send")
                    || lower.equals("search") || lower.equals("go") || lower.equals("next")
                    || lower.equals("return")) {
                return true;
            }
        }
        int id = keyView.getId();
        if (id != View.NO_ID && keyView.getResources() != null) {
            try {
                String entry = keyView.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
                return entry.contains("enter") || entry.contains("action");
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static void makeWindowTranslucent(View root) {
        InputMethodService ims = findInputMethodService(root.getContext());
        if (ims == null || ims.getWindow() == null) {
            return;
        }
        Window window = ims.getWindow().getWindow();
        if (window == null) {
            return;
        }
        View decor = window.getDecorView();
        if (decor == null || decor != root.getRootView() || decor.getTag(TAG_WINDOW_DONE) != null) {
            return;
        }
        decor.setTag(TAG_WINDOW_DONE, Boolean.TRUE);
        try {
            window.setFormat(PixelFormat.TRANSLUCENT);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setNavigationBarColor(Color.TRANSPARENT);
            decor.setBackground(null);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                configureWindowApi29(window);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                configureWindowApi30(window);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                configureWindowApi31(ims, window);
            }
        } catch (Throwable ignored) {}
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private static void configureWindowApi29(Window window) {
        window.setNavigationBarContrastEnforced(false);
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static void configureWindowApi30(Window window) {
        WindowManager.LayoutParams attrs = window.getAttributes();
        int fitTypes = attrs.getFitInsetsTypes();
        int navMask = WindowInsets.Type.navigationBars();
        if ((fitTypes & navMask) != 0) {
            attrs.setFitInsetsTypes(fitTypes & ~navMask);
            window.setAttributes(attrs);
        }
        window.setDecorFitsSystemWindows(false);
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private static void configureWindowApi31(InputMethodService ims, Window window) {
        if (HonorLiquidGlass.isAvailable()) {
            return;
        }
        WindowManager wm = (WindowManager) ims.getSystemService(Context.WINDOW_SERVICE);
        if (wm != null && wm.isCrossWindowBlurEnabled()) {
            window.setBackgroundBlurRadius(Math.round(dpToPx(ims, 24f)));
        }
    }

    @Nullable
    private static InputMethodService findInputMethodService(@Nullable Context context) {
        Context cursor = context;
        while (cursor != null) {
            if (cursor instanceof InputMethodService) {
                return (InputMethodService) cursor;
            }
            if (!(cursor instanceof ContextWrapper)) {
                return null;
            }
            cursor = ((ContextWrapper) cursor).getBaseContext();
        }
        return null;
    }

    private static float dpToPx(@Nullable Context context, float dp) {
        if (context == null || context.getResources() == null) {
            return dp * 3f;
        }
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics());
    }
}
