package app.morphe.extension.gboard.liquid;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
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
    private static final int TAG_WINDOW_CLEARED = 0x53414C05;
    private static final int TAG_APPLIED_SIG = 0x53414C06;
    private static final int TAG_BODY_TARGET = 0x53414C07;
    private static final int TAG_ORIG_TEXT_COLOR = 0x53414C08;
    private static final int TAG_ORIG_COMPOUND_TINT = 0x53414C09;
    private static final int TAG_ORIG_IMAGE_TINT = 0x53414C0A;
    private static final Object NULL_SENTINEL = new Object();

    /** Any container covering >= 70% of display height is a full-screen wrapper, never the keyboard slab. */
    static final float FULLSCREEN_HEIGHT_RATIO = 0.7f;
    private static final float MIN_BODY_WIDTH_RATIO = 0.6f;
    private static final float MIN_BODY_HEIGHT_DP = 80f;
    static final float KEY_CORNER_DP = 10f;
    static final float KEY_INSET_HORIZONTAL_DP = 3f;
    static final float KEY_INSET_VERTICAL_DP = 4f;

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
                root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override
                    public void onViewAttachedToWindow(View v) {}

                    @Override
                    public void onViewDetachedFromWindow(View v) {
                        try {
                            clearWindowBlurIfNeeded(v, true);
                            v.setTag(TAG_APPLIED_SIG, null);
                            v.setTag(TAG_WINDOW_CLEARED, null);
                            v.setTag(TAG_REFRESH_QUEUED, null);
                        } catch (Throwable ignored) {}
                    }
                });
                ViewTreeObserver vto = root.getViewTreeObserver();
                if (vto != null) {
                    vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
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
            if (isKeyStateDirty(keyView)) {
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

    /** Resolves a contrast-verified Liquid action accent color independent of wallpaper tint. */
    public static int resolveAccentColor(@Nullable Context context, boolean dark) {
        return LiquidPalette.accentBaseColor(dark);
    }

    static LiquidGlassDrawable createSurfaceDrawable(
            @Nullable Context context,
            LiquidGlassDrawable.SurfaceKind kind,
            boolean dark) {
        float cornerDp = kind == LiquidGlassDrawable.SurfaceKind.BODY ? 20f
                : kind == LiquidGlassDrawable.SurfaceKind.POPUP ? 14f
                : KEY_CORNER_DP;
        float radiusPx = dpToPx(context, cornerDp);
        float strokePx = Math.max(1f, dpToPx(context, 1f));
        int accent = resolveAccentColor(context, dark);
        return new LiquidGlassDrawable(kind, dark, radiusPx, strokePx, accent);
    }

    interface ViewMetrics {
        int getWidth(View view);
        int getHeight(View view);
        void getLocationInWindow(View view, int[] outLocation);
        default int getDisplayHeight(@Nullable Context context) {
            return 0;
        }
        default int getPaddingLeft(View view) {
            return view.getPaddingLeft();
        }
        default int getPaddingTop(View view) {
            return view.getPaddingTop();
        }
        default int getPaddingRight(View view) {
            return view.getPaddingRight();
        }
        default int getPaddingBottom(View view) {
            return view.getPaddingBottom();
        }
    }

    @Nullable
    private static volatile ViewMetrics sViewMetricsForTest;
    @Nullable
    private static volatile ForegroundAdapter sForegroundAdapterForTest;

    interface ForegroundAdapter {
        int getCurrentTextColor(TextView tv);
        @Nullable Object captureTextColors(TextView tv);
        void setTextColor(TextView tv, int color);
        void restoreTextColors(TextView tv, @Nullable Object original);
        @Nullable Object captureCompoundTint(TextView tv);
        boolean matchesCompoundTint(TextView tv, int color);
        void setCompoundTint(TextView tv, int color);
        void restoreCompoundTint(TextView tv, @Nullable Object original);
        @Nullable Object captureImageTint(ImageView iv);
        boolean matchesImageTint(ImageView iv, int color);
        void setImageTint(ImageView iv, int color);
        void restoreImageTint(ImageView iv, @Nullable Object original);
    }

    static void setViewMetricsForTest(@Nullable ViewMetrics metrics) {
        sViewMetricsForTest = metrics;
    }

    static void setForegroundAdapterForTest(@Nullable ForegroundAdapter adapter) {
        sForegroundAdapterForTest = adapter;
    }

    private static int viewWidth(View view) {
        ViewMetrics m = sViewMetricsForTest;
        return m != null ? m.getWidth(view) : view.getWidth();
    }

    private static int viewHeight(View view) {
        ViewMetrics m = sViewMetricsForTest;
        return m != null ? m.getHeight(view) : view.getHeight();
    }

    private static int viewPaddingLeft(View view) {
        ViewMetrics m = sViewMetricsForTest;
        return m != null ? m.getPaddingLeft(view) : view.getPaddingLeft();
    }

    private static int viewPaddingTop(View view) {
        ViewMetrics m = sViewMetricsForTest;
        return m != null ? m.getPaddingTop(view) : view.getPaddingTop();
    }

    private static int viewPaddingRight(View view) {
        ViewMetrics m = sViewMetricsForTest;
        return m != null ? m.getPaddingRight(view) : view.getPaddingRight();
    }

    private static int viewPaddingBottom(View view) {
        ViewMetrics m = sViewMetricsForTest;
        return m != null ? m.getPaddingBottom(view) : view.getPaddingBottom();
    }

    private static int displayHeightPx(@Nullable Context context) {
        ViewMetrics m = sViewMetricsForTest;
        if (m != null) {
            int testHeight = m.getDisplayHeight(context);
            if (testHeight > 0) {
                return testHeight;
            }
        }
        if (context != null && context.getResources() != null) {
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            if (dm != null && dm.heightPixels > 0) {
                return dm.heightPixels;
            }
        }
        return 0;
    }

    private static void viewLocationInWindow(View view, int[] outLocation) {
        ViewMetrics m = sViewMetricsForTest;
        if (m != null) {
            m.getLocationInWindow(view, outLocation);
            return;
        }
        try {
            view.getLocationInWindow(outLocation);
        } catch (Throwable ignored) {}
    }

    static boolean isFullScreenWrapper(int heightPx, int displayHeightPx) {
        return displayHeightPx > 0 && heightPx >= displayHeightPx * FULLSCREEN_HEIGHT_RATIO;
    }

    private static RectF makeRect(float left, float top, float right, float bottom) {
        RectF rect = new RectF();
        rect.left = left;
        rect.top = top;
        rect.right = right;
        rect.bottom = bottom;
        return rect;
    }

    private static int clampKeyInset(int sizePx, int requestedInsetPx) {
        if (sizePx <= 0 || requestedInsetPx <= 0) {
            return 0;
        }
        return Math.min(requestedInsetPx, sizePx / 4);
    }

    static RectF computeKeyBounds(int width, int height, int insetX, int insetY) {
        int safeW = Math.max(0, width);
        int safeH = Math.max(0, height);
        int left = clampKeyInset(safeW, insetX);
        int top = clampKeyInset(safeH, insetY);
        int right = Math.max(left, safeW - left);
        int bottom = Math.max(top, safeH - top);
        return makeRect(left, top, right, bottom);
    }

    static RectF computeAccentKeyBounds(
            int width,
            int height,
            int padLeft,
            int padTop,
            int padRight,
            int padBottom,
            int minInsetPx) {
        return computeKeyBounds(width, height, minInsetPx, minInsetPx);
    }

    static float computeAccentCornerRadius(@Nullable Context context, @Nullable RectF bounds) {
        return dpToPx(context, KEY_CORNER_DP);
    }

    static void applyToRoot(View root) {
        Context ctx = root.getContext();
        boolean dark = isDarkMode(ctx);
        int accent = resolveAccentColor(ctx, dark);
        boolean honor = HonorLiquidGlass.isAvailable();
        makeWindowTranslucent(root);

        // Never enable full-window liquid glass on the IME window; clear any stale state once.
        clearWindowBlurIfNeeded(root, false);

        int displayHeight = displayHeightPx(ctx);
        int rootW = viewWidth(root);
        int rootH = viewHeight(root);
        View bodyTarget = findKeyboardBodyContainer(root, rootW, rootH, displayHeight);

        // Keep full-screen InputView wrappers strictly transparent so apps above stay clear.
        if (root != bodyTarget) {
            clearSingleViewBodyGlass(root);
        }

        View previousTarget = getTrackedBodyTarget(root);
        if (previousTarget != null && previousTarget != bodyTarget) {
            clearSingleViewBodyGlass(previousTarget);
            root.setTag(TAG_BODY_TARGET, null);
        }

        if (bodyTarget != null) {
            int bw = viewWidth(bodyTarget);
            int bh = viewHeight(bodyTarget);
            if (!isFullScreenWrapper(bh, displayHeight) && bw > 0 && bh > 0) {
                float bodyRadius = dpToPx(ctx, 20f);
                RectF bounds = new RectF(0f, 0f, bw, bh);
                String sig = buildSignature(
                        bodyTarget, LiquidGlassDrawable.SurfaceKind.BODY, bw, bh, dark, accent, honor);

                if (!sig.equals(bodyTarget.getTag(TAG_APPLIED_SIG))) {
                    stripOpaqueContainerBackgrounds(root, bodyTarget);
                    if (honor) {
                        boolean applied = HonorLiquidGlass.applyViewGlass(
                                bodyTarget, LiquidGlassDrawable.SurfaceKind.BODY, bounds, bodyRadius, dark, accent);
                        if (applied) {
                            bodyTarget.setBackground(null);
                        } else {
                            applyFallbackDrawable(bodyTarget, LiquidGlassDrawable.SurfaceKind.BODY, dark);
                        }
                    } else {
                        applyFallbackDrawable(bodyTarget, LiquidGlassDrawable.SurfaceKind.BODY, dark);
                    }
                    bodyTarget.setTag(TAG_APPLIED_SIG, sig);
                    bodyTarget.setTag(TAG_STYLED, Boolean.TRUE);
                }
                root.setTag(TAG_BODY_TARGET, new WeakReference<>(bodyTarget));
            } else {
                clearSingleViewBodyGlass(bodyTarget);
                root.setTag(TAG_BODY_TARGET, null);
            }
        } else {
            stripOpaqueContainerBackgrounds(root, null);
        }

        styleKeyChildren(root, dark, accent);
    }

    @Nullable
    static View findKeyboardBodyContainer(View root, int rootW, int rootH, int displayHeight) {
        if (!isFullScreenWrapper(rootH, displayHeight) && rootW > 0 && rootH > 0) {
            return root;
        }
        if (!(root instanceof ViewGroup)) {
            return null;
        }
        Context ctx = root.getContext();
        int minHeight = Math.round(dpToPx(ctx, MIN_BODY_HEIGHT_DP));
        int minWidth = rootW > 0 ? Math.round(rootW * MIN_BODY_WIDTH_RATIO) : 0;

        View named = findNamedKeyboardBody((ViewGroup) root, minWidth, minHeight, displayHeight);
        if (named != null) {
            return named;
        }
        View withKeys = findLargestCandidate((ViewGroup) root, minWidth, minHeight, displayHeight, true);
        if (withKeys != null) {
            return withKeys;
        }
        return findLargestCandidate((ViewGroup) root, minWidth, minHeight, displayHeight, false);
    }

    @Nullable
    private static View findNamedKeyboardBody(
            ViewGroup group, int minWidth, int minHeight, int displayHeight) {
        View best = null;
        int bestPriority = Integer.MAX_VALUE;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!(child instanceof ViewGroup) || isSoftKeyView(child) || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            int cw = viewWidth(child);
            int ch = viewHeight(child);
            int priority = keyboardBodyIdPriority(child);
            if (priority < bestPriority && isValidBodyCandidate(cw, ch, minWidth, minHeight, displayHeight)) {
                best = child;
                bestPriority = priority;
                continue;
            }
            View nested = findNamedKeyboardBody((ViewGroup) child, minWidth, minHeight, displayHeight);
            if (nested != null) {
                int nestedPriority = keyboardBodyIdPriority(nested);
                if (nestedPriority < bestPriority) {
                    best = nested;
                    bestPriority = nestedPriority;
                }
            }
        }
        return best;
    }

    private static int keyboardBodyIdPriority(View view) {
        int id = view.getId();
        if (id == View.NO_ID || view.getResources() == null) {
            return Integer.MAX_VALUE;
        }
        try {
            String entry = view.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
            if (entry.equals("input_area") || entry.equals("keyboard_area")) {
                return 0;
            }
            if (entry.equals("keyboard_holder") || entry.equals("keyboard_view_holder")) {
                return 1;
            }
        } catch (Throwable ignored) {}
        return Integer.MAX_VALUE;
    }

    @Nullable
    private static View findLargestCandidate(
            ViewGroup group,
            int minWidth,
            int minHeight,
            int displayHeight,
            boolean requireSoftKeyDescendant) {
        View best = null;
        long bestArea = -1L;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!(child instanceof ViewGroup) || isSoftKeyView(child) || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            int cw = viewWidth(child);
            int ch = viewHeight(child);
            if (isFullScreenWrapper(ch, displayHeight)) {
                View nested = findLargestCandidate(
                        (ViewGroup) child, minWidth, minHeight, displayHeight, requireSoftKeyDescendant);
                if (nested != null) {
                    long nestedArea = (long) viewWidth(nested) * viewHeight(nested);
                    if (nestedArea > bestArea) {
                        bestArea = nestedArea;
                        best = nested;
                    }
                }
                continue;
            }
            if (!isValidBodyCandidate(cw, ch, minWidth, minHeight, displayHeight)) {
                continue;
            }
            if (requireSoftKeyDescendant && !containsSoftKeyView((ViewGroup) child)) {
                continue;
            }
            long area = (long) cw * ch;
            if (area > bestArea) {
                bestArea = area;
                best = child;
            }
        }
        return best;
    }

    private static boolean isValidBodyCandidate(
            int w, int h, int minWidth, int minHeight, int displayHeight) {
        if (w <= 0 || h <= 0) {
            return false;
        }
        if (isFullScreenWrapper(h, displayHeight)) {
            return false;
        }
        if (w < minWidth || h < minHeight) {
            return false;
        }
        return true;
    }

    private static boolean containsSoftKeyView(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            if (isSoftKeyView(child)) {
                return true;
            }
            if (child instanceof ViewGroup && containsSoftKeyView((ViewGroup) child)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static View getTrackedBodyTarget(View root) {
        Object tag = root.getTag(TAG_BODY_TARGET);
        if (tag instanceof WeakReference<?>) {
            Object ref = ((WeakReference<?>) tag).get();
            if (ref instanceof View) {
                return (View) ref;
            }
        }
        return null;
    }

    private static void clearSingleViewBodyGlass(View view) {
        if (view.getTag(TAG_STYLED) != null || view.getTag(TAG_APPLIED_SIG) != null) {
            HonorLiquidGlass.clearViewGlass(view);
            view.setTag(TAG_STYLED, null);
            view.setTag(TAG_APPLIED_SIG, null);
        }
        if (view.getBackground() instanceof LiquidGlassDrawable) {
            view.setBackground(null);
        }
    }

    private static void applyToKey(View keyView) {
        Context ctx = keyView.getContext();
        boolean dark = isDarkMode(ctx);
        int accent = resolveAccentColor(ctx, dark);
        applyKeyGlass(keyView, dark, accent);
    }

    private static void applyKeyGlass(View keyView, boolean dark, int accent) {
        Context ctx = keyView.getContext();
        boolean honor = HonorLiquidGlass.isAvailable();
        LiquidGlassDrawable.SurfaceKind kind = classifyKeySurface(keyView);
        boolean isAccent = kind == LiquidGlassDrawable.SurfaceKind.ACCENT_KEY;

        int w = viewWidth(keyView);
        int h = viewHeight(keyView);
        String sig = buildSignature(keyView, kind, w, h, dark, accent, honor);
        if (sig.equals(keyView.getTag(TAG_APPLIED_SIG))) {
            ensureSurfaceForeground(keyView, kind, dark);
            return;
        }

        int rawInsetX = Math.round(dpToPx(ctx, KEY_INSET_HORIZONTAL_DP));
        int rawInsetY = Math.round(dpToPx(ctx, KEY_INSET_VERTICAL_DP));
        int insetX = w > 0 ? clampKeyInset(w, rawInsetX) : rawInsetX;
        int insetY = h > 0 ? clampKeyInset(h, rawInsetY) : rawInsetY;

        float radiusPx = dpToPx(ctx, KEY_CORNER_DP);
        RectF bounds = (w > 0 && h > 0) ? computeKeyBounds(w, h, insetX, insetY) : null;
        if (isAccent) {
            stripConflictingChildBackgrounds(keyView);
            centerAccentKeyIcon(keyView);
        }

        keyView.setTag(TAG_STYLED, Boolean.TRUE);
        keyView.setTag(TAG_APPLIED_SIG, sig);
        if (honor && bounds != null) {
            boolean applied = HonorLiquidGlass.applyViewGlass(keyView, kind, bounds, radiusPx, dark, accent);
            if (applied) {
                keyView.setBackground(null);
                ensureSurfaceForeground(keyView, kind, dark);
                return;
            }
        }
        applyFallbackDrawable(keyView, kind, dark);
        Drawable bg = keyView.getBackground();
        if (bg instanceof LiquidGlassDrawable) {
            LiquidGlassDrawable glass = (LiquidGlassDrawable) bg;
            glass.setInsets(insetX, insetY, insetX, insetY);
            glass.setPillShape(false);
        }
        keyView.setElevation(dpToPx(ctx, 1.5f));
        ensureSurfaceForeground(keyView, kind, dark);
    }

    private static void centerAccentKeyIcon(View keyView) {
        try {
            keyView.setPadding(0, 0, 0, 0);
        } catch (Throwable ignored) {}
        if (!(keyView instanceof ViewGroup)) {
            return;
        }
        centerAccentKeyChildren((ViewGroup) keyView);
    }

    private static void centerAccentKeyChildren(ViewGroup group) {
        try {
            if (group instanceof LinearLayout) {
                ((LinearLayout) group).setGravity(Gravity.CENTER);
            }
        } catch (Throwable ignored) {}
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            try {
                child.setPadding(0, 0, 0, 0);
                child.setTranslationX(0f);
                child.setTranslationY(0f);
                ViewGroup.LayoutParams lp = child.getLayoutParams();
                if (lp instanceof FrameLayout.LayoutParams) {
                    FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) lp;
                    flp.gravity = Gravity.CENTER;
                    flp.setMargins(0, 0, 0, 0);
                    child.setLayoutParams(flp);
                } else if (lp instanceof LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) lp;
                    llp.gravity = Gravity.CENTER;
                    llp.setMargins(0, 0, 0, 0);
                    child.setLayoutParams(llp);
                } else if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    mlp.setMargins(0, 0, 0, 0);
                    child.setLayoutParams(mlp);
                }
                if (child instanceof ImageView) {
                    ((ImageView) child).setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                }
            } catch (Throwable ignored) {}
            if (child instanceof ViewGroup) {
                centerAccentKeyChildren((ViewGroup) child);
            }
        }
    }

    private static void stripConflictingChildBackgrounds(View view) {
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            Drawable bg = child.getBackground();
            if (bg != null && !(bg instanceof LiquidGlassDrawable)) {
                child.setBackground(null);
            }
            if (child instanceof ViewGroup) {
                stripConflictingChildBackgrounds(child);
            }
        }
    }

    static void applyPopupStyle(View popupView) {
        Context ctx = popupView.getContext();
        boolean dark = isDarkMode(ctx);
        int accent = resolveAccentColor(ctx, dark);
        boolean honor = HonorLiquidGlass.isAvailable();

        clearWindowBlurIfNeeded(popupView, false);

        float radiusPx = dpToPx(ctx, 14f);
        int w = viewWidth(popupView);
        int h = viewHeight(popupView);
        String sig = buildSignature(popupView, LiquidGlassDrawable.SurfaceKind.POPUP, w, h, dark, accent, honor);
        if (sig.equals(popupView.getTag(TAG_APPLIED_SIG))) {
            ensureSurfaceForeground(popupView, LiquidGlassDrawable.SurfaceKind.POPUP, dark);
            return;
        }

        RectF bounds = (w > 0 && h > 0) ? new RectF(0f, 0f, w, h) : null;
        popupView.setTag(TAG_STYLED, Boolean.TRUE);
        popupView.setTag(TAG_APPLIED_SIG, sig);
        if (honor && bounds != null) {
            if (HonorLiquidGlass.applyViewGlass(
                    popupView, LiquidGlassDrawable.SurfaceKind.POPUP, bounds, radiusPx, dark, accent)) {
                popupView.setBackground(null);
                ensureSurfaceForeground(popupView, LiquidGlassDrawable.SurfaceKind.POPUP, dark);
                return;
            }
        }
        applyFallbackDrawable(popupView, LiquidGlassDrawable.SurfaceKind.POPUP, dark);
        popupView.setElevation(dpToPx(ctx, 6f));
        ensureSurfaceForeground(popupView, LiquidGlassDrawable.SurfaceKind.POPUP, dark);
    }

    private static boolean isKeyStateDirty(View keyView) {
        Context ctx = keyView.getContext();
        boolean dark = isDarkMode(ctx);
        int accent = resolveAccentColor(ctx, dark);
        LiquidGlassDrawable.SurfaceKind kind = classifyKeySurface(keyView);
        String sig = buildSignature(
                keyView, kind, viewWidth(keyView), viewHeight(keyView), dark, accent, HonorLiquidGlass.isAvailable());
        return !sig.equals(keyView.getTag(TAG_APPLIED_SIG)) || !hasExpectedForeground(keyView, kind, dark);
    }

    private static String buildSignature(
            View view,
            LiquidGlassDrawable.SurfaceKind kind,
            int w,
            int h,
            boolean dark,
            int accent,
            boolean honor) {
        int[] loc = new int[2];
        viewLocationInWindow(view, loc);
        return kind.ordinal() + ":" + w + "x" + h + "@" + loc[0] + "," + loc[1]
                + ":" + (dark ? 1 : 0) + ":" + accent + ":" + (honor ? 1 : 0);
    }

    private static void clearWindowBlurIfNeeded(View view, boolean force) {
        if (!HonorLiquidGlass.isAvailable()) {
            return;
        }
        if (!force && view.getTag(TAG_WINDOW_CLEARED) != null) {
            return;
        }
        HonorLiquidGlass.clearWindowBlur(view);
        view.setTag(TAG_WINDOW_CLEARED, Boolean.TRUE);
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

    private static void stripOpaqueContainerBackgrounds(View view, @Nullable View protectedBody) {
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || isSoftKeyView(child) || child == protectedBody) {
                continue;
            }
            Drawable bg = child.getBackground();
            if (bg != null && !(bg instanceof LiquidGlassDrawable)) {
                child.setBackground(null);
            }
            if (child instanceof ViewGroup) {
                stripOpaqueContainerBackgrounds(child, protectedBody);
            }
        }
    }

    private static void clearRootGlass(View root) {
        clearWindowBlurIfNeeded(root, false);
        View tracked = getTrackedBodyTarget(root);
        if (tracked != null) {
            clearSingleViewBodyGlass(tracked);
            root.setTag(TAG_BODY_TARGET, null);
        }
        if (root.getTag(TAG_STYLED) != null || root.getTag(TAG_APPLIED_SIG) != null) {
            HonorLiquidGlass.clearViewGlass(root);
            if (root.getBackground() instanceof LiquidGlassDrawable) {
                root.setBackground(null);
            }
            root.setTag(TAG_STYLED, null);
            root.setTag(TAG_APPLIED_SIG, null);
        }
        if (root instanceof ViewGroup) {
            clearKeyTags((ViewGroup) root);
        }
        restoreForegroundRecursive(root);
    }

    private static void clearKeyTags(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            if (child.getTag(TAG_STYLED) != null || child.getTag(TAG_APPLIED_SIG) != null) {
                HonorLiquidGlass.clearViewGlass(child);
                if (child.getBackground() instanceof LiquidGlassDrawable) {
                    child.setBackground(null);
                }
                child.setTag(TAG_STYLED, null);
                child.setTag(TAG_APPLIED_SIG, null);
            }
            if (child instanceof ViewGroup) {
                clearKeyTags((ViewGroup) child);
            }
        }
    }

    static void ensureSurfaceForeground(
            View surfaceRoot,
            LiquidGlassDrawable.SurfaceKind kind,
            boolean dark) {
        List<TextView> texts = new ArrayList<>();
        List<ImageView> images = new ArrayList<>();
        collectForegroundViews(surfaceRoot, texts, images);
        float maxTextSize = findMaxTextSize(texts);

        for (TextView tv : texts) {
            boolean secondary = isSecondaryLegend(tv, kind, maxTextSize);
            int targetColor = LiquidPalette.foregroundForSurface(kind, dark, secondary);
            applyTextViewColor(tv, targetColor);
        }

        int iconColor = LiquidPalette.foregroundForSurface(kind, dark, false);
        for (ImageView iv : images) {
            applyImageViewColor(iv, iconColor);
        }
    }

    private static void applyTextViewColor(TextView tv, int targetColor) {
        ForegroundAdapter adapter = sForegroundAdapterForTest;
        if (adapter != null) {
            if (tv.getTag(TAG_ORIG_TEXT_COLOR) == null) {
                Object orig = adapter.captureTextColors(tv);
                tv.setTag(TAG_ORIG_TEXT_COLOR, orig != null ? orig : NULL_SENTINEL);
            }
            if (adapter.getCurrentTextColor(tv) != targetColor) {
                adapter.setTextColor(tv, targetColor);
            }
            if (tv.getTag(TAG_ORIG_COMPOUND_TINT) == null) {
                Object origC = adapter.captureCompoundTint(tv);
                tv.setTag(TAG_ORIG_COMPOUND_TINT, origC != null ? origC : NULL_SENTINEL);
            }
            if (!adapter.matchesCompoundTint(tv, targetColor)) {
                adapter.setCompoundTint(tv, targetColor);
            }
            return;
        }
        snapshotTextViewForeground(tv);
        if (tv.getCurrentTextColor() != targetColor) {
            tv.setTextColor(targetColor);
        }
        ColorStateList targetTint = ColorStateList.valueOf(targetColor);
        if (!matchesSingleColorTint(tv.getCompoundDrawableTintList(), targetColor)) {
            tv.setCompoundDrawableTintList(targetTint);
        }
    }

    private static void applyImageViewColor(ImageView iv, int iconColor) {
        ForegroundAdapter adapter = sForegroundAdapterForTest;
        if (adapter != null) {
            if (iv.getTag(TAG_ORIG_IMAGE_TINT) == null) {
                Object captured = adapter.captureImageTint(iv);
                iv.setTag(TAG_ORIG_IMAGE_TINT, captured != null ? captured : NULL_SENTINEL);
            }
            if (!adapter.matchesImageTint(iv, iconColor)) {
                adapter.setImageTint(iv, iconColor);
            }
            return;
        }
        snapshotImageViewTint(iv);
        if (!matchesSingleColorTint(iv.getImageTintList(), iconColor)) {
            iv.setImageTintList(ColorStateList.valueOf(iconColor));
        }
    }

    private static boolean matchesImageViewColor(ImageView iv, int iconColor) {
        ForegroundAdapter adapter = sForegroundAdapterForTest;
        if (adapter != null) {
            return adapter.matchesImageTint(iv, iconColor);
        }
        return matchesSingleColorTint(iv.getImageTintList(), iconColor);
    }

    private static boolean hasExpectedForeground(
            View surfaceRoot,
            LiquidGlassDrawable.SurfaceKind kind,
            boolean dark) {
        List<TextView> texts = new ArrayList<>();
        List<ImageView> images = new ArrayList<>();
        collectForegroundViews(surfaceRoot, texts, images);
        float maxTextSize = findMaxTextSize(texts);

        ForegroundAdapter adapter = sForegroundAdapterForTest;
        for (TextView tv : texts) {
            int expected = LiquidPalette.foregroundForSurface(kind, dark, isSecondaryLegend(tv, kind, maxTextSize));
            int current = adapter != null ? adapter.getCurrentTextColor(tv) : tv.getCurrentTextColor();
            if (current != expected) {
                return false;
            }
        }
        int expectedIcon = LiquidPalette.foregroundForSurface(kind, dark, false);
        for (ImageView iv : images) {
            if (!matchesImageViewColor(iv, expectedIcon)) {
                return false;
            }
        }
        return true;
    }

    private static void collectForegroundViews(
            View view,
            List<TextView> texts,
            List<ImageView> images) {
        if (view instanceof TextView) {
            texts.add((TextView) view);
        } else if (view instanceof ImageView) {
            images.add((ImageView) view);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child != null) {
                    collectForegroundViews(child, texts, images);
                }
            }
        }
    }

    private static float findMaxTextSize(List<TextView> texts) {
        float max = 0f;
        for (TextView tv : texts) {
            try {
                float size = tv.getTextSize();
                if (size > max) {
                    max = size;
                }
            } catch (Throwable ignored) {}
        }
        return max;
    }

    private static boolean isSecondaryLegend(
            TextView tv,
            LiquidGlassDrawable.SurfaceKind kind,
            float maxTextSize) {
        if (kind == LiquidGlassDrawable.SurfaceKind.ACCENT_KEY) {
            return false;
        }
        String entry = resourceEntryName(tv);
        if (entry != null && (entry.contains("hint")
                || entry.contains("secondary")
                || entry.contains("sub_label")
                || entry.contains("label_secondary"))) {
            return true;
        }
        try {
            float size = tv.getTextSize();
            return maxTextSize > 0f && size > 0f && size < maxTextSize * 0.88f;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void snapshotTextViewForeground(TextView tv) {
        if (tv.getTag(TAG_ORIG_TEXT_COLOR) == null) {
            ColorStateList origColors = tv.getTextColors();
            tv.setTag(TAG_ORIG_TEXT_COLOR, origColors != null ? origColors : NULL_SENTINEL);
        }
        if (tv.getTag(TAG_ORIG_COMPOUND_TINT) == null) {
            ColorStateList origTint = tv.getCompoundDrawableTintList();
            tv.setTag(TAG_ORIG_COMPOUND_TINT, origTint != null ? origTint : NULL_SENTINEL);
        }
    }

    private static void snapshotImageViewTint(ImageView iv) {
        if (iv.getTag(TAG_ORIG_IMAGE_TINT) == null) {
            ColorStateList origTint = iv.getImageTintList();
            iv.setTag(TAG_ORIG_IMAGE_TINT, origTint != null ? origTint : NULL_SENTINEL);
        }
    }

    private static void restoreForegroundRecursive(View view) {
        ForegroundAdapter adapter = sForegroundAdapterForTest;
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            Object origText = tv.getTag(TAG_ORIG_TEXT_COLOR);
            if (origText != null) {
                if (adapter != null) {
                    adapter.restoreTextColors(tv, origText == NULL_SENTINEL ? null : origText);
                } else if (origText instanceof ColorStateList) {
                    tv.setTextColor((ColorStateList) origText);
                }
                tv.setTag(TAG_ORIG_TEXT_COLOR, null);
            }
            Object origCompound = tv.getTag(TAG_ORIG_COMPOUND_TINT);
            if (origCompound != null) {
                if (adapter != null) {
                    adapter.restoreCompoundTint(tv, origCompound == NULL_SENTINEL ? null : origCompound);
                } else {
                    tv.setCompoundDrawableTintList(
                            origCompound instanceof ColorStateList ? (ColorStateList) origCompound : null);
                }
                tv.setTag(TAG_ORIG_COMPOUND_TINT, null);
            }
        } else if (view instanceof ImageView) {
            ImageView iv = (ImageView) view;
            Object origTint = iv.getTag(TAG_ORIG_IMAGE_TINT);
            if (origTint != null) {
                if (adapter != null) {
                    adapter.restoreImageTint(iv, origTint == NULL_SENTINEL ? null : origTint);
                } else {
                    iv.setImageTintList(origTint instanceof ColorStateList ? (ColorStateList) origTint : null);
                }
                iv.setTag(TAG_ORIG_IMAGE_TINT, null);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child != null) {
                    restoreForegroundRecursive(child);
                }
            }
        }
    }

    private static boolean matchesSingleColorTint(@Nullable ColorStateList list, int color) {
        return list != null && !list.isStateful() && list.getDefaultColor() == color;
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

    static LiquidGlassDrawable.SurfaceKind classifyKeySurface(View keyView) {
        if (isAccentKey(keyView)) {
            return LiquidGlassDrawable.SurfaceKind.ACCENT_KEY;
        }
        if (isModifierKey(keyView)) {
            return LiquidGlassDrawable.SurfaceKind.MODIFIER_KEY;
        }
        return LiquidGlassDrawable.SurfaceKind.KEY;
    }

    @Nullable
    private static String resourceEntryName(View view) {
        int id = view.getId();
        if (id == View.NO_ID || view.getResources() == null) {
            return null;
        }
        try {
            return view.getResources().getResourceEntryName(id).toLowerCase(Locale.ROOT);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isAccentKey(View keyView) {
        String entry = resourceEntryName(keyView);
        if (entry != null && (entry.contains("enter") || entry.contains("action"))) {
            return true;
        }
        CharSequence desc = keyView.getContentDescription();
        if (desc != null) {
            String lower = desc.toString().toLowerCase(Locale.ROOT);
            return lower.equals("enter") || lower.equals("done") || lower.equals("send")
                    || lower.equals("search") || lower.equals("go") || lower.equals("next")
                    || lower.equals("return");
        }
        return false;
    }

    private static boolean isModifierKey(View keyView) {
        String entry = resourceEntryName(keyView);
        if (entry != null && (entry.contains("shift")
                || entry.contains("del")
                || entry.contains("backspace")
                || entry.contains("symbol")
                || entry.contains("switch")
                || entry.contains("language")
                || entry.contains("globe")
                || entry.contains("emoji")
                || entry.contains("voice")
                || entry.contains("mic")
                || entry.contains("tab"))) {
            return true;
        }
        CharSequence desc = keyView.getContentDescription();
        if (desc != null) {
            String lower = desc.toString().toLowerCase(Locale.ROOT);
            if (lower.equals("shift") || lower.equals("caps lock")
                    || lower.equals("backspace") || lower.equals("delete")
                    || lower.equals("symbols") || lower.equals("letters")
                    || lower.equals("switch language") || lower.equals("next keyboard")
                    || lower.equals("emoji") || lower.equals("voice input")
                    || lower.equals("microphone") || lower.equals("tab")) {
                return true;
            }
        }
        return hasImageChildWithoutText(keyView);
    }

    private static boolean hasImageChildWithoutText(View root) {
        List<TextView> texts = new ArrayList<>();
        List<ImageView> images = new ArrayList<>();
        collectForegroundViews(root, texts, images);
        if (images.isEmpty()) {
            return false;
        }
        for (TextView tv : texts) {
            CharSequence text = tv.getText();
            if (text != null && text.length() > 0) {
                return false;
            }
        }
        return true;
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
        // Keep the full-screen IME window transparent instead of blurring apps above the keyboard.
        window.setBackgroundBlurRadius(0);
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
