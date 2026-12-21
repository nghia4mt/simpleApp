package app.morphe.extension.facebook.feed;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.AbsoluteSizeSpan;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import app.morphe.extension.shared.Utils;

/**
 * Keeps colored-background (large centered text) posts inside their background container.
 *
 * <p>Facebook renders those posts with three different engines: plain {@link TextView}s,
 * RenderCore views (such as {@code RCTextView}, which extend {@link View} and hold an
 * {@link Layout} field), and Litho {@code TextDrawable}s mounted inside a
 * {@code ComponentHost}/{@code BaseMountingView}. This walks each resumed activity's window
 * on global layout and throttled scroll changes, finds centered large layouts whose text
 * overflows their background box, and shrinks (or, as a last resort, ellipsizes) the layout
 * in place. Registered from {@code SettingsEntry.onActivityResumed}, so no obfuscated class
 * hook is needed. Every reflective operation is defensive so a layout quirk can never crash
 * Facebook.
 */
public final class BackgroundPostTextFix {

    /** Colored-background posts use large text; ordinary feed text stays untouched. */
    private static final float MIN_CANDIDATE_SP = 18f;
    /** Below this the text stops shrinking and starts ellipsizing instead. */
    private static final float MIN_TEXT_SP = 11f;
    /** Minimum delay between scroll-triggered checks. */
    private static final long SCROLL_THROTTLE_MS = 80L;
    /** Trailing check after the last scroll event. */
    private static final long SCROLL_TRAILING_MS = 120L;
    /** Binary search iterations for the best fitting text scale. */
    private static final int SCALE_SEARCH_ITERATIONS = 16;

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    @Nullable
    private static final Handler MAIN_HANDLER = createMainHandler();

    /** Per-activity listeners and scroll throttle, removed when the activity leaves the front. */
    private static final WeakHashMap<Activity, Watch> WATCHES = new WeakHashMap<>();

    /** Last checked text/size/dimensions per TextView, so a pass that changes nothing stays a no-op. */
    private static final WeakHashMap<TextView, State> STATES = new WeakHashMap<>();

    /** Layouts already checked or rebuilt, keyed weakly so recycled layouts can be collected. */
    private static final WeakHashMap<Layout, Boolean> PROCESSED_LAYOUTS = new WeakHashMap<>();

    // Reflective metadata caches: each class is scanned at most once.
    private static final ConcurrentHashMap<Class<?>, List<Field>> LAYOUT_FIELDS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, List<Field>> DRAWABLE_SOURCE_FIELDS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, List<Field>> SINGLE_DRAWABLE_FIELDS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, List<Field>> OBJECT_FIELDS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, List<Field>> FLOAT_FIELDS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, List<Method>> GET_DRAWABLES_METHODS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, List<Method>> SPARSE_COMPAT_METHODS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, List<Method>> ABSOLUTE_DIP_METHODS =
            new ConcurrentHashMap<>();

    /** Re-entrancy guard: shrinking text requests a layout, which must not recurse into this pass. */
    private static boolean checking;

    private BackgroundPostTextFix() {
    }

    @Nullable
    private static Handler createMainHandler() {
        try {
            Looper looper = Looper.getMainLooper();
            return looper != null ? new Handler(looper) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** What was last seen for one text view. */
    private static final class State {
        final int textHash;
        final int width;
        final int height;
        final float textSizePx;

        State(int textHash, int width, int height, float textSizePx) {
            this.textHash = textHash;
            this.width = width;
            this.height = height;
            this.textSizePx = textSizePx;
        }

        boolean matches(int textHash, int width, int height, float textSizePx) {
            return this.textHash == textHash && this.width == width && this.height == height
                    && Float.compare(this.textSizePx, textSizePx) == 0;
        }
    }

    /** All listeners registered for one activity window. */
    private static final class Watch {
        final View decorView;
        final ViewTreeObserver.OnGlobalLayoutListener layoutListener;
        final ViewTreeObserver.OnScrollChangedListener scrollListener;
        final ScrollThrottle throttle;

        Watch(View decorView,
                ViewTreeObserver.OnGlobalLayoutListener layoutListener,
                ViewTreeObserver.OnScrollChangedListener scrollListener,
                ScrollThrottle throttle) {
            this.decorView = decorView;
            this.layoutListener = layoutListener;
            this.scrollListener = scrollListener;
            this.throttle = throttle;
        }
    }

    /**
     * Registers the lifecycle callbacks once and attaches to {@code activity} right away (the
     * registration happens during this activity's own resume, so its callback would be missed).
     */
    public static void install(@Nullable Activity activity) {
        try {
            if (activity == null) return;
            Application application = applicationOf(activity);
            if (application != null && REGISTERED.compareAndSet(false, true)) {
                application.registerActivityLifecycleCallbacks(new Callbacks());
            }
            attach(activity);
        } catch (Throwable ignored) {
            // Never let a layout fix break Facebook's own resume path.
        }
    }

    @Nullable
    private static Application applicationOf(Activity activity) {
        try {
            Application application = activity.getApplication();
            if (application != null) return application;
            Context context = Utils.getContext();
            if (context instanceof Application) return (Application) context;
            if (context != null && context.getApplicationContext() instanceof Application) {
                return (Application) context.getApplicationContext();
            }
        } catch (Throwable ignored) {
            // Fall through to null; the direct attach below still works.
        }
        return null;
    }

    private static void attach(Activity activity) {
        try {
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            if (activity.getWindow() == null) return;
            final View decorView = activity.getWindow().getDecorView();
            if (decorView == null) return;
            synchronized (WATCHES) {
                if (WATCHES.containsKey(activity)) return;
                ViewTreeObserver observer = decorView.getViewTreeObserver();
                if (observer == null || !observer.isAlive()) return;

                final ScrollThrottle throttle = new ScrollThrottle(decorView);
                final ViewTreeObserver.OnGlobalLayoutListener layoutListener =
                        new ViewTreeObserver.OnGlobalLayoutListener() {
                            @Override
                            public void onGlobalLayout() {
                                try {
                                    checkTree(decorView);
                                } catch (Throwable ignored) {
                                }
                            }
                        };
                final ViewTreeObserver.OnScrollChangedListener scrollListener =
                        new ViewTreeObserver.OnScrollChangedListener() {
                            @Override
                            public void onScrollChanged() {
                                try {
                                    throttle.onScroll();
                                } catch (Throwable ignored) {
                                }
                            }
                        };

                observer.addOnGlobalLayoutListener(layoutListener);
                observer.addOnScrollChangedListener(scrollListener);
                WATCHES.put(activity, new Watch(decorView, layoutListener, scrollListener, throttle));
            }
        } catch (Throwable ignored) {
            // A window that cannot be watched simply keeps Facebook's own layout.
        }
    }

    private static void detach(Activity activity) {
        try {
            if (activity == null) return;
            Watch watch;
            synchronized (WATCHES) {
                watch = WATCHES.remove(activity);
            }
            if (watch == null) return;
            watch.throttle.dispose();
            removeListeners(watch.decorView, watch.layoutListener, watch.scrollListener);
        } catch (Throwable ignored) {
            // Already gone; nothing to clean up.
        }
    }

    private static void removeListeners(View decorView,
            ViewTreeObserver.OnGlobalLayoutListener layoutListener,
            ViewTreeObserver.OnScrollChangedListener scrollListener) {
        try {
            if (decorView == null) return;
            ViewTreeObserver observer = decorView.getViewTreeObserver();
            if (observer == null) return;
            if (layoutListener != null) {
                try {
                    observer.removeOnGlobalLayoutListener(layoutListener);
                } catch (Throwable ignored) {
                }
            }
            if (scrollListener != null) {
                try {
                    observer.removeOnScrollChangedListener(scrollListener);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Throttles scroll events to at most one check per {@link #SCROLL_THROTTLE_MS}, with a trailing check. */
    private static final class ScrollThrottle {
        private final View decorView;
        private long lastRunTime;
        private boolean hasRun;
        private boolean tickScheduled;
        private boolean active = true;

        private final Runnable tickRunnable = new Runnable() {
            @Override
            public void run() {
                tickScheduled = false;
                if (!active) return;
                try {
                    long now = SystemClock.uptimeMillis();
                    if (!hasRun || now - lastRunTime >= SCROLL_THROTTLE_MS) {
                        hasRun = true;
                        lastRunTime = now;
                        checkTree(decorView);
                    } else if (!tickScheduled) {
                        tickScheduled = true;
                        post(MAIN_HANDLER, this, SCROLL_THROTTLE_MS - (now - lastRunTime));
                    }
                } catch (Throwable ignored) {
                }
            }
        };

        private final Runnable trailingRunnable = new Runnable() {
            @Override
            public void run() {
                if (!active) return;
                try {
                    hasRun = true;
                    lastRunTime = SystemClock.uptimeMillis();
                    checkTree(decorView);
                } catch (Throwable ignored) {
                }
            }
        };

        ScrollThrottle(View decorView) {
            this.decorView = decorView;
        }

        void onScroll() {
            if (!active) return;
            try {
                if (MAIN_HANDLER == null) {
                    checkTree(decorView);
                    return;
                }
                long now = SystemClock.uptimeMillis();
                long elapsed = hasRun ? now - lastRunTime : SCROLL_THROTTLE_MS;
                if (elapsed >= SCROLL_THROTTLE_MS) {
                    hasRun = true;
                    lastRunTime = now;
                    checkTree(decorView);
                } else if (!tickScheduled) {
                    tickScheduled = true;
                    MAIN_HANDLER.postDelayed(tickRunnable, SCROLL_THROTTLE_MS - elapsed);
                }
                MAIN_HANDLER.removeCallbacks(trailingRunnable);
                MAIN_HANDLER.postDelayed(trailingRunnable, SCROLL_TRAILING_MS);
            } catch (Throwable ignored) {
            }
        }

        void dispose() {
            active = false;
            try {
                if (MAIN_HANDLER != null) {
                    MAIN_HANDLER.removeCallbacks(tickRunnable);
                    MAIN_HANDLER.removeCallbacks(trailingRunnable);
                }
            } catch (Throwable ignored) {
            }
        }

        private static void post(@Nullable Handler handler, Runnable runnable, long delayMs) {
            try {
                if (handler != null) {
                    handler.postDelayed(runnable, Math.max(0L, delayMs));
                } else {
                    runnable.run();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static final class Callbacks implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityCreated(Activity activity, @Nullable Bundle savedInstanceState) {
        }

        @Override
        public void onActivityStarted(Activity activity) {
        }

        @Override
        public void onActivityResumed(Activity activity) {
            attach(activity);
        }

        @Override
        public void onActivityPaused(Activity activity) {
            detach(activity);
        }

        @Override
        public void onActivityStopped(Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
            detach(activity);
        }
    }

    /** One layout pass over the whole window. Guarded against re-entering itself mid-pass. */
    private static void checkTree(View decorView) {
        if (decorView == null) return;
        if (checking) return;
        checking = true;
        try {
            ArrayDeque<View> stack = new ArrayDeque<>();
            stack.push(decorView);
            while (!stack.isEmpty()) {
                View view = stack.pop();
                if (view == null) continue;
                if (view instanceof TextView) {
                    checkTextView((TextView) view);
                } else {
                    checkHolderView(view);
                }
                if (view instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) view;
                    checkMountedDrawables(group);
                    for (int index = group.getChildCount() - 1; index >= 0; index--) {
                        View child = group.getChildAt(index);
                        if (child != null) stack.push(child);
                    }
                }
            }
        } catch (Throwable ignored) {
            // A quirk in one pass must not break the next layout.
        } finally {
            checking = false;
        }
    }

    // ---------------------------------------------------------------------
    // Case A: TextView
    // ---------------------------------------------------------------------

    private static void checkTextView(TextView tv) {
        try {
            // Never touch text inputs, however large or centered they look.
            if (tv instanceof EditText) return;
            if (tv.getVisibility() != View.VISIBLE || !tv.isShown()) return;
            if (tv.getWidth() <= 0 || tv.getHeight() <= 0) return;
            if (tv.getResources() == null) return;
            Layout layout = tv.getLayout();
            if (layout == null) return;
            CharSequence text = tv.getText();
            if (text == null || text.length() == 0) return;

            float currentTextSizePx = tv.getTextSize();
            float effectiveSizePx = currentTextSizePx;
            float density = tv.getResources().getDisplayMetrics().density;
            boolean hasAbsoluteSpans = hasAbsoluteSizeSpans(text);
            if (hasAbsoluteSpans) {
                float spanMaxPx = maxAbsoluteSpanPx(text, density);
                if (spanMaxPx > effectiveSizePx) effectiveSizePx = spanMaxPx;
            }
            float candidatePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                    MIN_CANDIDATE_SP, tv.getResources().getDisplayMetrics());
            if (effectiveSizePx < candidatePx) return;
            if (!isCentered(tv)) return;

            int textHash = text.hashCode();
            int width = tv.getWidth();
            int height = tv.getHeight();
            synchronized (STATES) {
                State last = STATES.get(tv);
                if (last != null && last.matches(textHash, width, height, effectiveSizePx)) return;
                STATES.put(tv, new State(textHash, width, height, effectiveSizePx));
            }

            int availableHeight = height - tv.getPaddingTop() - tv.getPaddingBottom();
            if (availableHeight <= 0) return;

            ViewParent parentObject = tv.getParent();
            View parent = parentObject instanceof View ? (View) parentObject : null;
            int parentAvailableHeight = availableHeight;
            boolean parentOverflow = false;
            boolean parentTopOverflow = false;
            if (parent != null) {
                parentOverflow = tv.getBottom() > parent.getHeight() - parent.getPaddingBottom();
                parentTopOverflow = tv.getTop() < parent.getPaddingTop();
                parentAvailableHeight = parent.getHeight() - parent.getPaddingBottom()
                        - tv.getTop() - tv.getPaddingTop() - tv.getPaddingBottom();
            }
            boolean ownOverflow = layout.getHeight() > availableHeight;
            if (!ownOverflow && !parentOverflow && !parentTopOverflow) return;

            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).setClipChildren(true);
                ((ViewGroup) parent).setClipToPadding(true);
            }

            int targetHeight = Math.min(availableHeight, parentAvailableHeight);
            if (targetHeight <= 0) targetHeight = availableHeight;
            if (targetHeight <= 0) return;
            int textWidth = width - tv.getPaddingLeft() - tv.getPaddingRight();
            if (textWidth <= 0) return;

            float minSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                    MIN_TEXT_SP, tv.getResources().getDisplayMetrics());
            if (minSizePx >= effectiveSizePx) minSizePx = effectiveSizePx;
            fitText(tv, text, textWidth, targetHeight, minSizePx, effectiveSizePx,
                    hasAbsoluteSpans);
        } catch (Throwable ignored) {
            // One odd view must not stop the rest of the window being checked.
        }
    }

    private static boolean isCentered(TextView tv) {
        return (tv.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.CENTER_HORIZONTAL
                || tv.getTextAlignment() == View.TEXT_ALIGNMENT_CENTER;
    }

    /**
     * Shrinks {@code tv}'s text to the largest size whose measured height fits
     * {@code targetHeight}; if even {@link #MIN_TEXT_SP} does not fit, caps the line count at
     * what fits instead and ellipsizes the rest.
     */
    private static void fitText(TextView tv, CharSequence text, int textWidth, int targetHeight,
            float minSizePx, float currentSizePx, boolean hasAbsoluteSpans) {
        try {
            if (hasAbsoluteSpans) {
                fitSpannedText(tv, text, textWidth, targetHeight, minSizePx, currentSizePx);
                return;
            }

            Layout smallest = measure(tv, text, textWidth, minSizePx);
            if (smallest == null || smallest.getHeight() > targetHeight) {
                tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, minSizePx);
                int lineHeight = 0;
                if (smallest != null && smallest.getLineCount() > 1) {
                    lineHeight = smallest.getLineTop(1) - smallest.getLineTop(0);
                } else if (smallest != null) {
                    lineHeight = smallest.getHeight();
                }
                if (lineHeight <= 0) lineHeight = tv.getLineHeight();
                int fittingLines = lineHeight > 0 ? Math.max(1, targetHeight / lineHeight) : 1;
                tv.setMaxLines(fittingLines);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                return;
            }

            float low = minSizePx;
            float high = currentSizePx;
            float best = minSizePx;
            for (int iteration = 0; iteration < 20; iteration++) {
                float mid = (low + high) / 2f;
                Layout measured = measure(tv, text, textWidth, mid);
                if (measured != null && measured.getHeight() <= targetHeight) {
                    best = mid;
                    low = mid;
                } else {
                    high = mid;
                }
            }
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, best);
        } catch (Throwable ignored) {
        }
    }

    /** Scales AbsoluteSizeSpan-carrying text in a TextView, which setTextSize alone cannot resize. */
    private static void fitSpannedText(TextView tv, CharSequence text, int textWidth,
            int targetHeight, float minSizePx, float effectiveSizePx) {
        try {
            if (effectiveSizePx <= 0f) return;
            float minScale = Math.min(1f, minSizePx / effectiveSizePx);
            float baseTextSizePx = tv.getTextSize();
            Layout smallest = measureScaled(tv, text, textWidth, minScale, baseTextSizePx);
            if (smallest == null) return;
            if (smallest.getHeight() > targetHeight) {
                applyScaledSpannedText(tv, text, minScale, baseTextSizePx);
                int lineHeight = 0;
                if (smallest.getLineCount() > 1) {
                    lineHeight = smallest.getLineTop(1) - smallest.getLineTop(0);
                } else {
                    lineHeight = smallest.getHeight();
                }
                if (lineHeight <= 0) lineHeight = tv.getLineHeight();
                int fittingLines = lineHeight > 0 ? Math.max(1, targetHeight / lineHeight) : 1;
                tv.setMaxLines(fittingLines);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                return;
            }
            float low = minScale;
            float high = 1.0f;
            float best = minScale;
            for (int iteration = 0; iteration < SCALE_SEARCH_ITERATIONS; iteration++) {
                float mid = (low + high) / 2f;
                Layout measured = measureScaled(tv, text, textWidth, mid, baseTextSizePx);
                if (measured != null && measured.getHeight() <= targetHeight) {
                    best = mid;
                    low = mid;
                } else {
                    high = mid;
                }
            }
            applyScaledSpannedText(tv, text, best, baseTextSizePx);
        } catch (Throwable ignored) {
        }
    }

    private static void applyScaledSpannedText(TextView tv, CharSequence text, float scale,
            float baseTextSizePx) {
        try {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, baseTextSizePx * scale);
            tv.setText(hasAbsoluteSizeSpans(text) ? scaleAbsoluteSizeSpans(text, scale) : text);
        } catch (Throwable ignored) {
        }
    }

    /** Measures {@code text} wrapped at {@code widthPx} with a clone of the view's paint at {@code sizePx}. */
    @Nullable
    private static Layout measure(TextView tv, CharSequence text, int widthPx, float sizePx) {
        try {
            TextPaint paint = new TextPaint(tv.getPaint());
            paint.setTextSize(sizePx);
            StaticLayout.Builder builder = StaticLayout.Builder.obtain(text, 0, text.length(), paint, widthPx);
            Layout currentLayout = tv.getLayout();
            Layout.Alignment alignment = currentLayout != null && currentLayout.getAlignment() != null
                    ? currentLayout.getAlignment()
                    : (isCentered(tv) ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL);
            builder.setAlignment(alignment);
            builder.setLineSpacing(tv.getLineSpacingExtra(), tv.getLineSpacingMultiplier());
            builder.setIncludePad(tv.getIncludeFontPadding());
            builder.setBreakStrategy(tv.getBreakStrategy());
            builder.setHyphenationFrequency(tv.getHyphenationFrequency());
            return builder.build();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Measures a scaled copy of spanned text, scaling AbsoluteSizeSpan sizes along with the paint. */
    @Nullable
    private static Layout measureScaled(TextView tv, CharSequence text, int widthPx, float scale,
            float baseTextSizePx) {
        try {
            TextPaint paint = new TextPaint(tv.getPaint());
            paint.setTextSize(baseTextSizePx * scale);
            CharSequence measuredText = hasAbsoluteSizeSpans(text)
                    ? scaleAbsoluteSizeSpans(text, scale)
                    : text;
            StaticLayout.Builder builder = StaticLayout.Builder.obtain(
                    measuredText, 0, measuredText.length(), paint, widthPx);
            Layout currentLayout = tv.getLayout();
            Layout.Alignment alignment = currentLayout != null && currentLayout.getAlignment() != null
                    ? currentLayout.getAlignment()
                    : (isCentered(tv) ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL);
            builder.setAlignment(alignment);
            builder.setLineSpacing(tv.getLineSpacingExtra(), tv.getLineSpacingMultiplier());
            builder.setIncludePad(tv.getIncludeFontPadding());
            builder.setBreakStrategy(tv.getBreakStrategy());
            builder.setHyphenationFrequency(tv.getHyphenationFrequency());
            return builder.build();
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ---------------------------------------------------------------------
    // Case B: RenderCore-style views holding a Layout field
    // ---------------------------------------------------------------------

    private static void checkHolderView(View view) {
        try {
            if (view == null || view instanceof TextView) return;
            if (view.getVisibility() != View.VISIBLE || !view.isShown()) return;
            int viewHeight = view.getHeight() - view.getPaddingTop() - view.getPaddingBottom();
            int boundsHeight = viewHeight;
            ViewParent parentObj = view.getParent();
            if (parentObj instanceof View) {
                View parent = (View) parentObj;
                int parentHeight = parent.getHeight() - parent.getPaddingTop() - parent.getPaddingBottom();
                if (parentHeight > 0 && (view.getTop() < parent.getPaddingTop()
                        || view.getBottom() > parent.getHeight() - parent.getPaddingBottom())) {
                    boundsHeight = Math.min(boundsHeight > 0 ? boundsHeight : parentHeight, parentHeight);
                }
            }
            for (Field layoutField : layoutFields(view.getClass())) {
                try {
                    Object value = layoutField.get(view);
                    if (value instanceof Layout) {
                        fixLayoutHolder(view, layoutField, (Layout) value, view, boundsHeight,
                                viewHeight > 0 ? viewHeight : boundsHeight);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------------
    // Case C: Drawables mounted inside ComponentHost / BaseMountingView
    // ---------------------------------------------------------------------

    private static void checkMountedDrawables(ViewGroup group) {
        try {
            if (group == null) return;
            if (group.getVisibility() != View.VISIBLE || !group.isShown()) return;
            for (Method method : getDrawablesMethods(group.getClass())) {
                try {
                    Object result = method.invoke(group);
                    inspectContainerValue(result, group);
                } catch (Throwable ignored) {
                }
            }
            for (Field field : drawableSourceFields(group.getClass())) {
                try {
                    Object value = field.get(group);
                    inspectContainerValue(value, group);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void inspectContainerValue(Object value, ViewGroup hostGroup) {
        try {
            if (value == null) return;
            if (value instanceof Drawable) {
                inspectDrawable((Drawable) value, hostGroup);
            } else if (value instanceof Object[]) {
                Object[] array = (Object[]) value;
                for (Object item : array) {
                    if (item != null) inspectMountedElement(item, hostGroup);
                }
            } else if (value instanceof Collection) {
                for (Object item : (Collection<?>) value) {
                    inspectMountedElement(item, hostGroup);
                }
            } else if (value instanceof SparseArray) {
                SparseArray<?> sparse = (SparseArray<?>) value;
                int size = sparse.size();
                for (int index = 0; index < size; index++) {
                    inspectMountedElement(sparse.valueAt(index), hostGroup);
                }
            } else if (isSparseArrayCompatType(value.getClass())) {
                inspectSparseCompatValue(value, hostGroup);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void inspectSparseCompatValue(Object value, ViewGroup hostGroup) {
        try {
            List<Method> methods = sparseCompatMethods(value.getClass());
            if (methods.size() < 2) return;
            Method sizeMethod = methods.get(0);
            Method accessor = methods.get(1);
            Object sizeResult = sizeMethod.invoke(value);
            if (!(sizeResult instanceof Integer)) return;
            int size = (Integer) sizeResult;
            for (int index = 0; index < size; index++) {
                Object item = accessor.invoke(value, index);
                inspectMountedElement(item, hostGroup);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void inspectMountedElement(Object element, ViewGroup hostGroup) {
        try {
            if (element == null) return;
            if (element instanceof Drawable) {
                inspectDrawable((Drawable) element, hostGroup);
                return;
            }
            if (element instanceof View) return;
            Drawable drawable = extractMountedDrawable(element);
            if (drawable != null) inspectDrawable(drawable, hostGroup);
        } catch (Throwable ignored) {
        }
    }

    @Nullable
    private static Drawable extractMountedDrawable(Object holder) {
        try {
            for (Field field : singleDrawableFields(holder.getClass())) {
                try {
                    Object value = field.get(holder);
                    if (value instanceof Drawable) return (Drawable) value;
                } catch (Throwable ignored) {
                }
            }
            for (Field field : objectFields(holder.getClass())) {
                try {
                    Object value = field.get(holder);
                    if (value instanceof Drawable) return (Drawable) value;
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void inspectDrawable(Drawable drawable, View hostView) {
        try {
            if (drawable == null || hostView == null) return;
            int rawBoundsHeight = 0;
            Rect bounds = drawable.getBounds();
            if (bounds != null) rawBoundsHeight = bounds.height();
            int boxHeight = rawBoundsHeight;
            int hostHeight = hostView.getHeight();
            if (boxHeight <= 0) {
                boxHeight = hostHeight - hostView.getPaddingTop() - hostView.getPaddingBottom();
            }
            if (hostHeight > 0 && boxHeight > hostHeight) boxHeight = hostHeight;
            ViewParent parentObj = hostView.getParent();
            if (parentObj instanceof View) {
                View parent = (View) parentObj;
                int parentHeight = parent.getHeight() - parent.getPaddingTop() - parent.getPaddingBottom();
                if (parentHeight > 0 && (hostView.getTop() < parent.getPaddingTop()
                        || hostView.getBottom() > parent.getHeight() - parent.getPaddingBottom())) {
                    boxHeight = Math.min(boxHeight, parentHeight);
                }
            }
            if (boxHeight <= 0) return;
            int holderHeight = rawBoundsHeight > 0 ? rawBoundsHeight : boxHeight;
            for (Field layoutField : layoutFields(drawable.getClass())) {
                try {
                    Object value = layoutField.get(drawable);
                    if (value instanceof Layout) {
                        fixLayoutHolder(drawable, layoutField, (Layout) value, hostView,
                                boxHeight, holderHeight);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------------
    // Shared in-place Layout fix
    // ---------------------------------------------------------------------

    private static void fixLayoutHolder(Object holder, Field layoutField, Layout layout,
            View hostView, int boxHeight, int holderHeight) {
        try {
            if (holder == null || layoutField == null || layout == null || hostView == null) return;
            if (boxHeight <= 0) return;
            synchronized (PROCESSED_LAYOUTS) {
                if (PROCESSED_LAYOUTS.containsKey(layout)) return;
            }

            TextPaint paint = layout.getPaint();
            if (paint == null) return;
            CharSequence text = layout.getText();
            if (text == null || text.length() == 0) return;
            if (layout.getWidth() <= 0) return;

            float currentSizePx = paint.getTextSize();
            float effectiveSizePx = currentSizePx;
            float density = densityOf(hostView);
            if (text instanceof Spanned) {
                float spanMaxPx = maxAbsoluteSpanPx(text, density);
                if (spanMaxPx > effectiveSizePx) effectiveSizePx = spanMaxPx;
            }
            float candidatePx = spToPx(hostView, MIN_CANDIDATE_SP);
            if (effectiveSizePx < candidatePx) return;
            if (!isCenteredLayout(layout)) return;

            int safetyPad = (int) dpToPx(hostView, 12f);
            int targetHeight = boxHeight > safetyPad * 2 ? boxHeight - safetyPad : boxHeight;
            if (targetHeight <= 0) return;
            if (layout.getHeight() <= targetHeight) {
                markProcessed(layout);
                return;
            }

            float minSizePx = spToPx(hostView, MIN_TEXT_SP);
            float minScale = effectiveSizePx > 0f ? minSizePx / effectiveSizePx : 1f;
            if (minScale > 1f) minScale = 1f;
            if (minScale <= 0f) minScale = 0.01f;
            int width = layout.getWidth();

            Layout minLayout = buildHolderLayout(layout, width, minScale, 0, null);
            if (minLayout == null) return;

            Layout newLayout;
            if (minLayout.getHeight() <= targetHeight) {
                // Binary-search the largest scale that still fits.
                float low = minScale;
                float high = 1.0f;
                Layout best = minLayout;
                for (int iteration = 0; iteration < SCALE_SEARCH_ITERATIONS; iteration++) {
                    float mid = (low + high) / 2f;
                    Layout candidate = buildHolderLayout(layout, width, mid, 0, null);
                    if (candidate != null && candidate.getHeight() <= targetHeight) {
                        best = candidate;
                        low = mid;
                    } else {
                        high = mid;
                    }
                }
                newLayout = best;
            } else {
                // Even the minimum readable size overflows: cap lines and ellipsize.
                int lineHeight;
                if (minLayout.getLineCount() > 1) {
                    lineHeight = minLayout.getLineTop(1) - minLayout.getLineTop(0);
                } else {
                    lineHeight = minLayout.getHeight();
                }
                if (lineHeight <= 0) {
                    TextPaint minPaint = minLayout.getPaint();
                    float fallbackSize = minPaint != null ? minPaint.getTextSize() : 12f;
                    lineHeight = Math.max(1, (int) Math.ceil(fallbackSize));
                }
                int fittingLines = Math.max(1, targetHeight / lineHeight);
                Layout ellipsized = buildHolderLayout(layout, width, minScale, fittingLines,
                        TextUtils.TruncateAt.END);
                if (ellipsized == null) return;
                newLayout = ellipsized;
            }

            try {
                layoutField.set(holder, newLayout);
            } catch (Throwable ignored) {
                return;
            }
            markProcessed(newLayout);
            markProcessed(layout);

            int oldHeight = layout.getHeight();
            int newHeight = newLayout.getHeight();
            float oldExpectedOffset = (holderHeight - oldHeight) / 2f;
            float newOffset = Math.max(0f, (holderHeight - newHeight) / 2f);
            updateHolderOffset(holder, oldExpectedOffset, newOffset);

            if (hostView instanceof ViewGroup) {
                try {
                    ViewGroup hostGroup = (ViewGroup) hostView;
                    hostGroup.setClipChildren(true);
                    hostGroup.setClipToPadding(true);
                } catch (Throwable ignored) {
                }
            }
            try {
                ViewParent parent = hostView.getParent();
                if (parent instanceof ViewGroup) {
                    ViewGroup parentGroup = (ViewGroup) parent;
                    parentGroup.setClipChildren(true);
                    parentGroup.setClipToPadding(true);
                }
            } catch (Throwable ignored) {
            }
            if (holder instanceof Drawable) {
                try {
                    ((Drawable) holder).invalidateSelf();
                } catch (Throwable ignored) {
                }
            }
            try {
                hostView.invalidate();
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
            // Never let one layout fix crash a traversal.
        }
    }

    private static void markProcessed(Layout layout) {
        if (layout == null) return;
        synchronized (PROCESSED_LAYOUTS) {
            PROCESSED_LAYOUTS.put(layout, Boolean.TRUE);
        }
    }

    private static void updateHolderOffset(Object holder, float oldExpectedOffset, float newOffset) {
        try {
            if (holder == null) return;
            for (Field field : floatFields(holder.getClass())) {
                try {
                    float value = field.getFloat(holder);
                    if (value < -0.5f || Math.abs(value - oldExpectedOffset) <= 2f) {
                        field.setFloat(holder, newOffset);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @Nullable
    private static Layout buildHolderLayout(Layout original, int width, float scale,
            int maxLines, @Nullable TextUtils.TruncateAt ellipsize) {
        try {
            CharSequence originalText = original.getText();
            TextPaint originalPaint = original.getPaint();
            if (originalText == null || originalText.length() == 0 || originalPaint == null) return null;
            TextPaint paint = new TextPaint(originalPaint);
            paint.setTextSize(originalPaint.getTextSize() * scale);
            CharSequence text = hasAbsoluteSizeSpans(originalText)
                    ? scaleAbsoluteSizeSpans(originalText, scale)
                    : originalText;
            StaticLayout.Builder builder = StaticLayout.Builder.obtain(
                    text, 0, text.length(), paint, width);
            Layout.Alignment alignment = original.getAlignment();
            if (alignment != null) builder.setAlignment(alignment);
            builder.setLineSpacing(original.getSpacingAdd(), original.getSpacingMultiplier());
            if (maxLines > 0) {
                builder.setMaxLines(maxLines);
                builder.setEllipsize(ellipsize != null ? ellipsize : TextUtils.TruncateAt.END);
            }
            return builder.build();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isCenteredLayout(Layout layout) {
        try {
            if (layout == null) return false;
            if (layout.getAlignment() == Layout.Alignment.ALIGN_CENTER) return true;
            if (layout.getLineCount() > 0) {
                return layout.getParagraphAlignment(0) == Layout.Alignment.ALIGN_CENTER;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    // ---------------------------------------------------------------------
    // AbsoluteSizeSpan helpers
    // ---------------------------------------------------------------------

    private static boolean hasAbsoluteSizeSpans(CharSequence text) {
        try {
            if (!(text instanceof Spanned)) return false;
            Spanned spanned = (Spanned) text;
            AbsoluteSizeSpan[] spans = spanned.getSpans(0, text.length(), AbsoluteSizeSpan.class);
            return spans != null && spans.length > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static float maxAbsoluteSpanPx(CharSequence text, float density) {
        float max = 0f;
        try {
            if (!(text instanceof Spanned)) return max;
            Spanned spanned = (Spanned) text;
            AbsoluteSizeSpan[] spans = spanned.getSpans(0, text.length(), AbsoluteSizeSpan.class);
            if (spans == null) return max;
            for (AbsoluteSizeSpan span : spans) {
                if (span == null) continue;
                float size = span.getSize();
                if (absoluteSpanIsDip(span)) size *= density;
                if (size > max) max = size;
            }
        } catch (Throwable ignored) {
        }
        return max;
    }

    private static boolean absoluteSpanIsDip(AbsoluteSizeSpan span) {
        try {
            List<Method> methods = ABSOLUTE_DIP_METHODS.computeIfAbsent(
                    AbsoluteSizeSpan.class, c -> {
                        List<Method> found = new ArrayList<>();
                        try {
                            Method method = c.getMethod("getDip");
                            if (method.getReturnType() == boolean.class) {
                                try {
                                    method.setAccessible(true);
                                } catch (Throwable ignored) {
                                }
                                found.add(method);
                            }
                        } catch (Throwable ignored) {
                        }
                        return found;
                    });
            if (!methods.isEmpty()) {
                Object result = methods.get(0).invoke(span);
                if (result instanceof Boolean) return (Boolean) result;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static SpannableStringBuilder scaleAbsoluteSizeSpans(CharSequence text, float scale) {
        SpannableStringBuilder builder = new SpannableStringBuilder(text);
        try {
            if (!(text instanceof Spanned)) return builder;
            Spanned spanned = (Spanned) text;
            AbsoluteSizeSpan[] spans = spanned.getSpans(0, text.length(), AbsoluteSizeSpan.class);
            if (spans == null) return builder;
            for (AbsoluteSizeSpan span : spans) {
                if (span == null) continue;
                int start = spanned.getSpanStart(span);
                int end = spanned.getSpanEnd(span);
                int flags = spanned.getSpanFlags(span);
                if (start < 0 || end < start) continue;
                builder.removeSpan(span);
                int newSize = Math.max(1, Math.round(span.getSize() * scale));
                AbsoluteSizeSpan replacement = absoluteSpanIsDip(span)
                        ? new AbsoluteSizeSpan(newSize, true)
                        : new AbsoluteSizeSpan(newSize);
                builder.setSpan(replacement, start, end, flags);
            }
        } catch (Throwable ignored) {
        }
        return builder;
    }

    // ---------------------------------------------------------------------
    // Units
    // ---------------------------------------------------------------------

    private static float densityOf(View view) {
        try {
            if (view != null && view.getResources() != null) {
                return view.getResources().getDisplayMetrics().density;
            }
        } catch (Throwable ignored) {
        }
        return 1f;
    }

    private static float dpToPx(View view, float dp) {
        try {
            if (view != null && view.getResources() != null) {
                return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp,
                        view.getResources().getDisplayMetrics());
            }
        } catch (Throwable ignored) {
        }
        return dp;
    }

    private static float spToPx(View view, float sp) {
        try {
            if (view != null && view.getResources() != null) {
                return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp,
                        view.getResources().getDisplayMetrics());
            }
        } catch (Throwable ignored) {
        }
        return sp;
    }

    // ---------------------------------------------------------------------
    // Reflective metadata caches
    // ---------------------------------------------------------------------

    private static List<Field> layoutFields(Class<?> clazz) {
        return LAYOUT_FIELDS.computeIfAbsent(clazz, c -> {
            List<Field> fields = new ArrayList<>();
            Class<?> current = c;
            while (current != null && current != Object.class) {
                boolean boundary = current == View.class || current == Drawable.class;
                try {
                    for (Field field : current.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers())) continue;
                        if (Layout.class.isAssignableFrom(field.getType())) {
                            try {
                                field.setAccessible(true);
                            } catch (Throwable ignored) {
                            }
                            fields.add(field);
                        }
                    }
                } catch (Throwable ignored) {
                }
                if (boundary) break;
                current = current.getSuperclass();
            }
            return fields;
        });
    }

    private static List<Field> drawableSourceFields(Class<?> clazz) {
        return DRAWABLE_SOURCE_FIELDS.computeIfAbsent(clazz, c -> {
            List<Field> fields = new ArrayList<>();
            Class<?> current = c;
            while (current != null && ViewGroup.class.isAssignableFrom(current)) {
                try {
                    for (Field field : current.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers())) continue;
                        Class<?> type = field.getType();
                        if (Drawable.class.isAssignableFrom(type)
                                || (type.isArray() && !type.getComponentType().isPrimitive())
                                || Collection.class.isAssignableFrom(type)
                                || SparseArray.class.isAssignableFrom(type)
                                || isSparseArrayCompatType(type)) {
                            try {
                                field.setAccessible(true);
                            } catch (Throwable ignored) {
                            }
                            fields.add(field);
                        }
                    }
                } catch (Throwable ignored) {
                }
                current = current.getSuperclass();
            }
            return fields;
        });
    }

    private static List<Field> singleDrawableFields(Class<?> clazz) {
        return SINGLE_DRAWABLE_FIELDS.computeIfAbsent(clazz, c -> {
            List<Field> fields = new ArrayList<>();
            Class<?> current = c;
            while (current != null && current != Object.class) {
                try {
                    for (Field field : current.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers())) continue;
                        if (Drawable.class.isAssignableFrom(field.getType())) {
                            try {
                                field.setAccessible(true);
                            } catch (Throwable ignored) {
                            }
                            fields.add(field);
                        }
                    }
                } catch (Throwable ignored) {
                }
                current = current.getSuperclass();
            }
            return fields;
        });
    }

    private static List<Field> objectFields(Class<?> clazz) {
        return OBJECT_FIELDS.computeIfAbsent(clazz, c -> {
            List<Field> fields = new ArrayList<>();
            Class<?> current = c;
            while (current != null && current != Object.class) {
                try {
                    for (Field field : current.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers())) continue;
                        if (field.getType() == Object.class) {
                            try {
                                field.setAccessible(true);
                            } catch (Throwable ignored) {
                            }
                            fields.add(field);
                        }
                    }
                } catch (Throwable ignored) {
                }
                current = current.getSuperclass();
            }
            return fields;
        });
    }

    private static List<Field> floatFields(Class<?> clazz) {
        return FLOAT_FIELDS.computeIfAbsent(clazz, c -> {
            List<Field> fields = new ArrayList<>();
            Class<?> current = c;
            while (current != null && current != Object.class
                    && current != View.class && current != Drawable.class) {
                try {
                    for (Field field : current.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers())) continue;
                        if (field.getType() == float.class) {
                            try {
                                field.setAccessible(true);
                            } catch (Throwable ignored) {
                            }
                            fields.add(field);
                        }
                    }
                } catch (Throwable ignored) {
                }
                current = current.getSuperclass();
            }
            return fields;
        });
    }

    private static List<Method> getDrawablesMethods(Class<?> clazz) {
        return GET_DRAWABLES_METHODS.computeIfAbsent(clazz, c -> {
            List<Method> methods = new ArrayList<>();
            try {
                Method method = c.getMethod("getDrawables");
                Class<?> returnType = method.getReturnType();
                if (List.class.isAssignableFrom(returnType)
                        || Collection.class.isAssignableFrom(returnType)) {
                    try {
                        method.setAccessible(true);
                    } catch (Throwable ignored) {
                    }
                    methods.add(method);
                }
            } catch (Throwable ignored) {
            }
            if (methods.isEmpty()) {
                Class<?> current = c;
                while (current != null && ViewGroup.class.isAssignableFrom(current)) {
                    try {
                        for (Method method : current.getDeclaredMethods()) {
                            if (!"getDrawables".equals(method.getName())) continue;
                            if (method.getParameterCount() != 0) continue;
                            Class<?> returnType = method.getReturnType();
                            if (!List.class.isAssignableFrom(returnType)
                                    && !Collection.class.isAssignableFrom(returnType)) {
                                continue;
                            }
                            try {
                                method.setAccessible(true);
                            } catch (Throwable ignored) {
                            }
                            methods.add(method);
                            break;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (!methods.isEmpty()) break;
                    current = current.getSuperclass();
                }
            }
            return methods;
        });
    }

    private static List<Method> sparseCompatMethods(Class<?> clazz) {
        return SPARSE_COMPAT_METHODS.computeIfAbsent(clazz, c -> {
            List<Method> methods = new ArrayList<>();
            try {
                Method sizeMethod = c.getMethod("size");
                Method accessor = null;
                try {
                    accessor = c.getMethod("valueAt", int.class);
                } catch (Throwable ignored) {
                }
                if (accessor == null) {
                    try {
                        accessor = c.getMethod("get", int.class);
                    } catch (Throwable ignored) {
                    }
                }
                if (sizeMethod.getReturnType() == int.class && accessor != null) {
                    try {
                        sizeMethod.setAccessible(true);
                    } catch (Throwable ignored) {
                    }
                    try {
                        accessor.setAccessible(true);
                    } catch (Throwable ignored) {
                    }
                    methods.add(sizeMethod);
                    methods.add(accessor);
                }
            } catch (Throwable ignored) {
            }
            return methods;
        });
    }

    private static boolean isSparseArrayCompatType(Class<?> type) {
        try {
            Class<?> current = type;
            while (current != null) {
                if ("androidx.collection.SparseArrayCompat".equals(current.getName())) return true;
                current = current.getSuperclass();
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
