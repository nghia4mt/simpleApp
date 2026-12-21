package app.morphe.extension.facebook.feed;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import app.morphe.extension.shared.Utils;

/**
 * Keeps colored-background (large centered text) posts inside their background container.
 *
 * <p>Facebook sizes those posts for short text; a long post can run past the bottom of the
 * colored area and draw over the Like/Comment/Share bar below it. This walks each resumed
 * activity's window after layout, finds a centered large {@link TextView} whose text overflows
 * itself or its parent, and shrinks the text (ellipsizing only as a last resort) so it fits.
 * Registered from {@code SettingsEntry.onActivityResumed}, so no obfuscated class hook is
 * needed. Every pass is defensive: a layout quirk here must never crash Facebook.
 */
public final class BackgroundPostTextFix {

    /** Colored-background posts use large text; ordinary feed text stays untouched. */
    private static final float MIN_CANDIDATE_SP = 18f;
    /** Below this the text stops shrinking and starts ellipsizing instead. */
    private static final float MIN_TEXT_SP = 12f;

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    /** Per-activity global-layout listeners, removed again when the activity leaves the front. */
    private static final WeakHashMap<Activity, ViewTreeObserver.OnGlobalLayoutListener> LISTENERS =
            new WeakHashMap<>();
    private static final WeakHashMap<Activity, View> DECOR_VIEWS = new WeakHashMap<>();

    /** Last checked text/size/dimensions per view, so a pass that changes nothing stays a no-op. */
    private static final WeakHashMap<TextView, State> STATES = new WeakHashMap<>();

    /** Re-entrancy guard: shrinking text requests a layout, which must not recurse into this pass. */
    private static boolean checking;

    private BackgroundPostTextFix() {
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
            View decorView = activity.getWindow().getDecorView();
            if (decorView == null) return;
            synchronized (LISTENERS) {
                if (LISTENERS.containsKey(activity)) return;
                ViewTreeObserver.OnGlobalLayoutListener listener = () -> checkTree(decorView);
                LISTENERS.put(activity, listener);
                DECOR_VIEWS.put(activity, decorView);
                decorView.getViewTreeObserver().addOnGlobalLayoutListener(listener);
            }
        } catch (Throwable ignored) {
            // A window that cannot be watched simply keeps Facebook's own layout.
        }
    }

    private static void detach(Activity activity) {
        try {
            if (activity == null) return;
            ViewTreeObserver.OnGlobalLayoutListener listener;
            View decorView;
            synchronized (LISTENERS) {
                listener = LISTENERS.remove(activity);
                decorView = DECOR_VIEWS.remove(activity);
            }
            if (listener != null && decorView != null) {
                decorView.getViewTreeObserver().removeOnGlobalLayoutListener(listener);
            }
        } catch (Throwable ignored) {
            // Already gone; nothing to clean up.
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
        if (checking) return;
        checking = true;
        try {
            ArrayDeque<View> stack = new ArrayDeque<>();
            stack.push(decorView);
            while (!stack.isEmpty()) {
                View view = stack.pop();
                if (view instanceof TextView) {
                    checkTextView((TextView) view);
                }
                if (view instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) view;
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

    private static void checkTextView(TextView tv) {
        try {
            // Never touch text inputs, however large or centered they look.
            if (tv instanceof EditText) return;
            if (tv.getVisibility() != View.VISIBLE || !tv.isShown()) return;
            if (tv.getWidth() <= 0 || tv.getHeight() <= 0) return;
            Layout layout = tv.getLayout();
            if (layout == null) return;
            CharSequence text = tv.getText();
            if (text == null || text.length() == 0) return;
            if (tv.getResources() == null) return;

            float currentTextSizePx = tv.getTextSize();
            float candidatePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                    MIN_CANDIDATE_SP, tv.getResources().getDisplayMetrics());
            if (currentTextSizePx < candidatePx) return;
            if (!isCentered(tv)) return;

            int textHash = text.hashCode();
            int width = tv.getWidth();
            int height = tv.getHeight();
            synchronized (STATES) {
                State last = STATES.get(tv);
                if (last != null && last.matches(textHash, width, height, currentTextSizePx)) return;
                STATES.put(tv, new State(textHash, width, height, currentTextSizePx));
            }

            int availableHeight = height - tv.getPaddingTop() - tv.getPaddingBottom();
            if (availableHeight <= 0) return;

            ViewParent parentObject = tv.getParent();
            View parent = parentObject instanceof View ? (View) parentObject : null;
            int parentAvailableHeight = availableHeight;
            boolean parentOverflow = false;
            if (parent != null) {
                parentOverflow = tv.getBottom() > parent.getHeight() - parent.getPaddingBottom();
                parentAvailableHeight = parent.getHeight() - parent.getPaddingBottom()
                        - tv.getTop() - tv.getPaddingTop() - tv.getPaddingBottom();
            }
            boolean ownOverflow = layout.getHeight() > availableHeight;
            if (!ownOverflow && !parentOverflow) return;

            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).setClipChildren(true);
                ((ViewGroup) parent).setClipToPadding(true);
            }

            int targetHeight = Math.min(availableHeight, parentAvailableHeight);
            if (targetHeight <= 0) return;
            int textWidth = width - tv.getPaddingLeft() - tv.getPaddingRight();
            if (textWidth <= 0) return;

            float minSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                    MIN_TEXT_SP, tv.getResources().getDisplayMetrics());
            if (minSizePx >= currentTextSizePx) minSizePx = currentTextSizePx;
            fitText(tv, text, textWidth, targetHeight, minSizePx, currentTextSizePx);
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
            float minSizePx, float currentTextSizePx) {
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
        float high = currentTextSizePx;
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
    }

    /** Measures {@code text} wrapped at {@code widthPx} with a clone of the view's paint at {@code sizePx}. */
    @Nullable
    @SuppressLint("ObsoleteSdkInt")
    private static Layout measure(TextView tv, CharSequence text, int widthPx, float sizePx) {
        try {
            if (Build.VERSION.SDK_INT >= 23) {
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
            }
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
