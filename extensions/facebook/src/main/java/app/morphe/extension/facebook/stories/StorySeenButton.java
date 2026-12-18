/*
 * Forked from:
 * https://github.com/SysAdminDoc/Hushfacebook/blob/main/extensions/facebook/src/main/java/app/morphe/extension/facebook/stories/StorySeenButton.java
 * Copyright 2026 Hushfacebook contributors (GPL-3.0).
 *
 * Modified for simpleApp (Facebook), 2026: wired to AnonymousStories,
 * Settings.MARK_STORIES_SEEN, and HushfeedPause without BurnInGuard or L10n.
 */
package app.morphe.extension.facebook.stories;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

import app.morphe.extension.facebook.settings.Settings;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.HushfeedPause;

/**
 * Optional "Mark as seen" eye button overlaid on Facebook's story viewer header.
 *
 * <p>Shows an eye with a slash while the active story card is held back anonymously, and a dimmed
 * solid eye once tapped or sent. Only visible when both {@link Settings#VIEW_STORIES_ANONYMOUSLY}
 * and {@link Settings#MARK_STORIES_SEEN} are enabled.
 */
@SuppressWarnings("unused")
public final class StorySeenButton {
    private static final String TAG = "SimpleAppStorySeenBtn";
    private static final String VIEWER = "com.facebook.stories.viewer.activity.StoryViewerActivity";

    static final int SIZE_DP = 40;
    static final int TOP_DP = 14;
    static final int CARD_TOP_DP = 16;
    static final int END_DP = 92;
    static final long STILL_TRANSFORMED_MS = 1000;
    static final int KNOWN_CARDS = 64;

    static final class Shown {
        final String account;
        final String card;
        @Nullable final Object viewer;

        Shown(String account, String card, @Nullable Object viewer) {
            this.account = account;
            this.card = card;
            this.viewer = viewer;
        }
    }

    static final class Active {
        final String card;
        @Nullable final Object viewer;

        Active(String card, @Nullable Object viewer) {
            this.card = card;
            this.viewer = viewer;
        }
    }

    static volatile Function<Object, String> cardIds = StorySeenButton::cardId;
    static volatile BiPredicate<String, String> sendNow = AnonymousStories::sendHeld;
    static volatile Predicate<Object> longPresses = StorySeenButton::longPressed;

    private static volatile boolean held;
    @Nullable private static volatile Shown shown;
    @Nullable private static volatile Active active;

    private static final Map<Activity, Object> viewers = new WeakHashMap<>();
    @Nullable private static volatile Object newest;
    @Nullable private static Object rebuilding;
    private static final Map<String, String> known = new LinkedHashMap<String, String>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > KNOWN_CARDS;
        }
    };
    private static volatile WeakReference<Activity> viewer = new WeakReference<>(null);
    private static volatile WeakReference<ImageView> button = new WeakReference<>(null);
    private static final Map<ImageView, Follower> followers = new WeakHashMap<>();

    private StorySeenButton() {
    }

    public static void onCard(@Nullable Object session, @Nullable Object bucket, @Nullable Object card) {
        try {
            Shown now = null;
            if (switchedOn() && card != null) {
                String id = cardIds.apply(card);
                String account = AnonymousStories.account(session);
                if (id != null && !id.isEmpty() && account != null) {
                    remember(id, account);
                    Object currentViewer = newest;
                    String current = activeIn(currentViewer);
                    if (current == null || current.equals(id)) {
                        now = new Shown(account, id, currentViewer);
                    }
                }
            }
            rebind(now);
        } catch (Throwable failure) {
            Log.e(TAG, "onCard failed", failure);
        }
    }

    public static void onCardLater(@Nullable Object bucket, @Nullable Object card, @Nullable Object helper) {
        try {
            onCard(helper == null ? null : helperSession(helper), bucket, card);
        } catch (Throwable failure) {
            Log.e(TAG, "onCardLater failed", failure);
        }
    }

    public static void onActive(@Nullable Object card) {
        try {
            String id = card == null ? null : cardIds.apply(card);
            if (id != null && id.isEmpty()) id = null;
            Object currentViewer = newest;
            active = id == null ? null : new Active(id, currentViewer);
            Shown now = null;
            if (id != null && switchedOn()) {
                String account;
                synchronized (known) {
                    account = known.get(id);
                }
                if (account != null) now = new Shown(account, id, currentViewer);
            }
            rebind(now);
        } catch (Throwable failure) {
            Log.e(TAG, "onActive failed", failure);
        }
    }

    public static void onState(@Nullable Object state) {
        try {
            boolean now = state != null && longPresses.test(state);
            if (now == held) return;
            held = now;
            Utils.runOnMainThreadNowOrLater(StorySeenButton::follow);
        } catch (Throwable failure) {
            Log.e(TAG, "onState failed", failure);
        }
    }

    public static void reacted(@Nullable Object session, @Nullable Object bucket, @Nullable Object card) {
        try {
            if (card == null || !switchedOn()) return;
            String id = cardIds.apply(card);
            if (id == null || id.isEmpty()) return;
            String account;
            synchronized (known) {
                account = known.get(id);
            }
            if (account == null) account = AnonymousStories.account(session);
            if (account == null) return;
            Active current = active;
            boolean onScreen = current != null && id.equals(current.card);
            if (AnonymousStories.MARKS.mark(account, id) == StoryMarks.State.MARKED && onScreen) {
                sendNow.test(account, id);
            }
            Utils.runOnMainThread(StorySeenButton::refresh);
        } catch (Throwable failure) {
            Log.e(TAG, "reacted failed", failure);
        }
    }

    private static void follow() {
        ImageView eye = button.get();
        if (eye == null) return;
        Follower follower = followers.get(eye);
        if (follower != null) follower.place();
    }

    @Nullable
    private static String activeIn(@Nullable Object viewerToken) {
        Active current = active;
        return current != null && current.viewer == viewerToken ? current.card : null;
    }

    private static void remember(String id, String account) {
        synchronized (known) {
            known.put(id, account);
        }
    }

    private static void rebind(@Nullable Shown now) {
        Shown was = shown;
        if (now == null && was == null) return;
        if (now != null && was != null && now.card.equals(was.card) && now.account.equals(was.account)
                && now.viewer == was.viewer) {
            return;
        }
        shown = now;
        Utils.runOnMainThread(StorySeenButton::refresh);
    }

    static boolean switchedOn() {
        return Utils.settingsReady() && !HushfeedPause.isPaused()
                && Settings.VIEW_STORIES_ANONYMOUSLY.get() && Settings.MARK_STORIES_SEEN.get();
    }

    public static void activityCreated(Activity activity) {
        try {
            if (activity == null || !isViewer(activity)) return;
            Object token = rebuilding != null ? rebuilding : new Object();
            rebuilding = null;
            viewers.put(activity, token);
            newest = token;
        } catch (Throwable failure) {
            Log.e(TAG, "activityCreated failed", failure);
        }
    }

    public static void activityResumed(Activity activity) {
        try {
            if (activity == null || !isViewer(activity)) return;
            newest = tokenOf(activity);
            viewer = new WeakReference<>(activity);
            refresh();
        } catch (Throwable failure) {
            Log.e(TAG, "activityResumed failed", failure);
        }
    }

    public static boolean isViewer(Activity activity) {
        for (Class<?> type = activity.getClass(); type != null; type = type.getSuperclass()) {
            if (VIEWER.equals(type.getName())) return true;
        }
        return false;
    }

    private static Object tokenOf(Activity activity) {
        Object token = viewers.get(activity);
        if (token == null) {
            token = new Object();
            viewers.put(activity, token);
        }
        return token;
    }

    public static void activityPaused(Activity activity) {
        try {
            if (viewer.get() != activity) return;
            viewer = new WeakReference<>(null);
            if (activity.isFinishing()) closed(viewers.get(activity));
            ImageView eye = button.get();
            if (eye != null) hide(eye);
        } catch (Throwable failure) {
            Log.e(TAG, "activityPaused failed", failure);
        }
    }

    public static void activityDestroyed(Activity activity) {
        try {
            if (activity == null || !isViewer(activity)) return;
            Object token = viewers.remove(activity);
            if (viewer.get() == activity) {
                viewer = new WeakReference<>(null);
                ImageView eye = button.get();
                if (eye != null) hide(eye);
            }
            if (token == null) return;
            if (activity.isChangingConfigurations()) {
                rebuilding = token;
                return;
            }
            closed(token);
        } catch (Throwable failure) {
            Log.e(TAG, "activityDestroyed failed", failure);
        }
    }

    private static void closed(@Nullable Object token) {
        if (token == null || token == newest) {
            forget();
            return;
        }
        Shown was = shown;
        if (was != null && was.viewer == token) shown = null;
        Active current = active;
        if (current != null && current.viewer == token) active = null;
    }

    private static void forget() {
        shown = null;
        active = null;
        newest = null;
        held = false;
        synchronized (known) {
            known.clear();
        }
    }

    static void refresh() {
        try {
            Activity activity = viewer.get();
            Shown now = shown;
            ImageView eye = button.get();
            if (activity == null || now == null || now.viewer == null || now.viewer != viewers.get(activity)
                    || !switchedOn()) {
                if (eye != null) hide(eye);
                return;
            }
            if (eye == null || eye.getContext() != activity || eye.getParent() == null) {
                eye = attach(activity);
                if (eye == null) return;
                button = new WeakReference<>(eye);
            }
            eye.setTag(now);
            show(eye, AnonymousStories.MARKS.state(now.account, now.card));
            Follower follower = followers.get(eye);
            if (follower != null) follower.place();
            else eye.setVisibility(held ? View.INVISIBLE : View.VISIBLE);
        } catch (Throwable failure) {
            Log.e(TAG, "refresh failed", failure);
        }
    }

    static void tapped(ImageView eye) {
        try {
            if (!(eye.getTag() instanceof Shown)) return;
            if (!switchedOn()) {
                hide(eye);
                return;
            }
            Shown bound = (Shown) eye.getTag();
            Context shownOn = eye.getContext();
            if (!(shownOn instanceof Activity) || bound.viewer == null || bound.viewer != viewers.get(shownOn)) {
                hide(eye);
                return;
            }
            String current = activeIn(bound.viewer);
            if (current != null && !current.equals(bound.card)) {
                hide(eye);
                return;
            }
            boolean onScreen = current != null;
            if (AnonymousStories.MARKS.mark(bound.account, bound.card) == StoryMarks.State.MARKED && onScreen) {
                sendNow.test(bound.account, bound.card);
            }
            StoryMarks.State now = AnonymousStories.MARKS.state(bound.account, bound.card);
            show(eye, now);
            eye.announceForAccessibility(describe(now));
        } catch (Throwable failure) {
            Log.e(TAG, "tapped failed", failure);
        }
    }

    static String describe(StoryMarks.State state) {
        switch (state) {
            case MARKED:
                return "Marked as seen";
            case SENT:
                return "Marked as seen and sent";
            default:
                return "Mark as seen";
        }
    }

    @Nullable
    private static ImageView attach(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        if (!(decor instanceof FrameLayout)) return null;
        float density = activity.getResources().getDisplayMetrics().density;
        ImageView eye = new ImageView(activity);
        eye.setImageDrawable(new Eye(density));
        eye.setScaleType(ImageView.ScaleType.CENTER);
        eye.setClickable(true);
        eye.setFocusable(true);
        eye.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        TypedValue ripple = new TypedValue();
        if (activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
                && ripple.resourceId != 0) {
            eye.setBackgroundResource(ripple.resourceId);
        }
        eye.setOnClickListener(view -> tapped((ImageView) view));
        int size = Math.round(SIZE_DP * density);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.END);
        WindowInsets insets = decor.getRootWindowInsets();
        params.topMargin = (insets == null ? 0 : insets.getSystemWindowInsetTop()) + Math.round(TOP_DP * density);
        params.setMarginEnd(Math.round(END_DP * density));
        ((ViewGroup) decor).addView(eye, params);
        Follower follower = new Follower(eye, decor);
        followers.put(eye, follower);
        decor.getViewTreeObserver().addOnPreDrawListener(follower);
        return eye;
    }

    static final class Follower implements ViewTreeObserver.OnPreDrawListener, Runnable {
        private final ImageView eye;
        private final View root;
        private final int[] at = new int[2];
        @Nullable private View card;
        private boolean sawCard;
        private int cardX = Integer.MIN_VALUE;
        private int cardY = Integer.MIN_VALUE;
        private long movedAt;

        Follower(ImageView eye, View root) {
            this.eye = eye;
            this.root = root;
        }

        @Override
        public boolean onPreDraw() {
            place();
            return true;
        }

        @Override
        public void run() {
            place();
        }

        void place() {
            try {
                if (!(eye.getTag() instanceof Shown) || eye.getParent() == null) return;
                if (held) {
                    visible(View.INVISIBLE);
                    return;
                }
                View now = findCard(root);
                if (now == null) {
                    card = null;
                    if (sawCard) {
                        visible(View.INVISIBLE);
                        return;
                    }
                    eye.setTranslationX(0);
                    eye.setTranslationY(0);
                    visible(View.VISIBLE);
                    return;
                }
                sawCard = true;
                now.getLocationInWindow(at);
                long clock = SystemClock.uptimeMillis();
                if (now != card || at[0] != cardX || at[1] != cardY) {
                    card = now;
                    cardX = at[0];
                    cardY = at[1];
                    movedAt = clock;
                }
                if (transformed(now, root)) {
                    long still = clock - movedAt;
                    if (still < STILL_TRANSFORMED_MS) {
                        visible(View.INVISIBLE);
                        eye.removeCallbacks(this);
                        eye.postDelayed(this, STILL_TRANSFORMED_MS - still);
                        return;
                    }
                }
                float density = eye.getResources().getDisplayMetrics().density;
                int[] origin = new int[2];
                root.getLocationInWindow(origin);
                float left = cardX - origin[0] + now.getWidth() - END_DP * density - eye.getWidth();
                float top = cardY - origin[1] + CARD_TOP_DP * density;
                eye.setTranslationX(Math.round(left - eye.getLeft()));
                eye.setTranslationY(Math.round(top - eye.getTop()));
                visible(View.VISIBLE);
            } catch (Throwable failure) {
                Log.e(TAG, "place failed", failure);
            }
        }

        private void visible(int visibility) {
            if (eye.getVisibility() != visibility) eye.setVisibility(visibility);
        }
    }

    private static boolean transformed(View view, View root) {
        for (View at = view; at != null && at != root; at = at.getParent() instanceof View ? (View) at.getParent() : null) {
            if (!at.getMatrix().isIdentity()) return true;
        }
        return false;
    }

    @Nullable
    static View findCard(View root) {
        int width = root.getWidth();
        if (width <= 0) return null;
        int[] origin = new int[2];
        root.getLocationInWindow(origin);
        int[] at = new int[2];
        ArrayDeque<View> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            View view = queue.poll();
            if (view.getVisibility() != View.VISIBLE) continue;
            int w = view.getWidth();
            int h = view.getHeight();
            if (view != root && w >= width * 0.6f && h > 0 && Math.abs(h * 9f - w * 16f) <= h * 9f * 0.03f) {
                view.getLocationInWindow(at);
                if (Math.abs(at[0] - origin[0]) <= width * 0.05f) return view;
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) queue.add(group.getChildAt(i));
            }
        }
        return null;
    }

    private static void hide(ImageView eye) {
        eye.setVisibility(View.GONE);
        eye.setTag(null);
    }

    private static void show(ImageView eye, StoryMarks.State state) {
        Drawable drawable = eye.getDrawable();
        if (drawable instanceof Eye) ((Eye) drawable).setState(state);
        eye.setContentDescription(describe(state));
        eye.setEnabled(state == StoryMarks.State.UNMARKED);
        eye.setAlpha(state == StoryMarks.State.UNMARKED ? 1f : 0.6f);
    }

    static final class Eye extends Drawable {
        private final float unit;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iris = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline = new Path();
        private StoryMarks.State state = StoryMarks.State.UNMARKED;

        Eye(float density) {
            unit = density;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2 * density);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setColor(Color.WHITE);
            stroke.setShadowLayer(2 * density, 0, 0, 0x66000000);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(Color.WHITE);
            fill.setShadowLayer(2 * density, 0, 0, 0x66000000);
            iris.setStyle(Paint.Style.FILL);
            iris.setColor(0xFF1C1E21);
        }

        void setState(StoryMarks.State state) {
            if (this.state == state) return;
            this.state = state;
            invalidateSelf();
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            float x = bounds.exactCenterX();
            float y = bounds.exactCenterY();
            float reach = 10 * unit;
            outline.reset();
            outline.moveTo(x - reach, y);
            outline.cubicTo(x - 5 * unit, y - 8 * unit, x + 5 * unit, y - 8 * unit, x + reach, y);
            outline.cubicTo(x + 5 * unit, y + 8 * unit, x - 5 * unit, y + 8 * unit, x - reach, y);
            outline.close();
            if (state == StoryMarks.State.UNMARKED) {
                canvas.drawPath(outline, stroke);
                canvas.drawCircle(x, y, 2.5f * unit, stroke);
                canvas.drawLine(x - 9 * unit, y + 9 * unit, x + 9 * unit, y - 9 * unit, stroke);
            } else {
                canvas.drawPath(outline, fill);
                canvas.drawCircle(x, y, 3 * unit, iris);
            }
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round(24 * unit);
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(24 * unit);
        }

        @Override
        public void setAlpha(int alpha) {
            stroke.setAlpha(alpha);
            fill.setAlpha(alpha);
            iris.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter filter) {
            stroke.setColorFilter(filter);
            fill.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Filled in by the patch: the id Facebook's seen helper queues for {@code card}. */
    @Nullable
    public static String cardId(Object card) {
        return null;
    }

    /** Filled in by the patch: the long press flag of the story viewer's card state. */
    public static boolean longPressed(Object state) {
        return false;
    }

    /** Filled in by the patch: the FbUserSession of the story viewer's seen helper. */
    @Nullable
    public static Object helperSession(Object helper) {
        return null;
    }
}
