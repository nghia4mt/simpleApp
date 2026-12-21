package app.morphe.extension.gboard.gestures;

import android.app.Dialog;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.List;

import app.morphe.extension.gboard.settings.GboardSettings;

/**
 * Runtime for GBrams-style swipe-down-to-hide-keyboard gesture on Gboard.
 * Wraps the SoftInputWindow's Window.Callback to detect fast vertical downward swipes
 * without interfering with normal typing, glide typing, or multi-touch input.
 */
public final class SwipeDownHideRuntime {
    private static final float MIN_SWIPE_DISTANCE_DP = 80f;
    private static final float MIN_SWIPE_VELOCITY_DP_PER_SEC = 320f;
    private static final float VERTICAL_SLOPE_RATIO = 2.2f;
    private static final float HORIZONTAL_DISQUALIFY_RATIO = 0.75f;
    private static final long MAX_SWIPE_DURATION_MS = 380L;

    private SwipeDownHideRuntime() {}

    public static void onStartInputView(
            @Nullable InputMethodService service,
            @Nullable EditorInfo editorInfo) {
        if (service == null) return;
        try {
            Dialog dialog = service.getWindow();
            if (dialog == null) return;
            Window window = dialog.getWindow();
            if (window == null) return;
            Window.Callback current = window.getCallback();
            if (current == null || current instanceof SwipeDownWindowCallback) {
                return;
            }
            window.setCallback(new SwipeDownWindowCallback(service, current));
        } catch (Throwable ignored) {}
    }

    /**
     * Pure gesture evaluation helper (also covered by JVM unit tests).
     */
    public static boolean shouldTriggerSwipeDown(
            float dx,
            float dy,
            long dtMs,
            float density,
            boolean disqualified) {
        if (disqualified || density <= 0f || dtMs <= 0L || dtMs > MAX_SWIPE_DURATION_MS) {
            return false;
        }
        float minDistancePx = MIN_SWIPE_DISTANCE_DP * density;
        if (dy < minDistancePx) {
            return false;
        }
        if (dy <= Math.abs(dx) * VERTICAL_SLOPE_RATIO) {
            return false;
        }
        float velocityYPxPerSec = dy / (dtMs / 1000f);
        return velocityYPxPerSec >= MIN_SWIPE_VELOCITY_DP_PER_SEC * density;
    }

    private static final class SwipeDownWindowCallback implements Window.Callback {
        private final WeakReference<InputMethodService> serviceRef;
        private final Window.Callback delegate;
        private final float touchSlopPx;
        private final float density;

        private float downX;
        private float downY;
        private long downTimeMs;
        private boolean tracking;
        private boolean disqualified;

        SwipeDownWindowCallback(
                @NonNull InputMethodService service,
                @NonNull Window.Callback delegate) {
            this.serviceRef = new WeakReference<>(service);
            this.delegate = delegate;
            this.touchSlopPx = ViewConfiguration.get(service).getScaledTouchSlop();
            this.density = service.getResources().getDisplayMetrics().density;
        }

        private void resetGesture() {
            tracking = false;
            disqualified = false;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            InputMethodService service = serviceRef.get();
            if (event == null || service == null || !GboardSettings.isSwipeDownHideEnabled(service)) {
                resetGesture();
                return delegate.dispatchTouchEvent(event);
            }

            int action = event.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    downTimeMs = event.getEventTime();
                    tracking = true;
                    disqualified = event.getPointerCount() > 1;
                    break;

                case MotionEvent.ACTION_POINTER_DOWN:
                    disqualified = true;
                    break;

                case MotionEvent.ACTION_MOVE:
                    if (tracking && !disqualified) {
                        if (event.getPointerCount() > 1) {
                            disqualified = true;
                        } else {
                            float dx = event.getRawX() - downX;
                            float dy = event.getRawY() - downY;
                            if (dy < -touchSlopPx) {
                                disqualified = true;
                            } else if (Math.hypot(dx, dy) > touchSlopPx
                                    && Math.abs(dx) > Math.abs(dy) * HORIZONTAL_DISQUALIFY_RATIO) {
                                disqualified = true;
                            }
                        }
                    }
                    break;

                case MotionEvent.ACTION_UP:
                    if (tracking && !disqualified) {
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        long dt = event.getEventTime() - downTimeMs;
                        if (shouldTriggerSwipeDown(dx, dy, dt, density, false)) {
                            resetGesture();
                            MotionEvent cancel = MotionEvent.obtain(event);
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            try {
                                delegate.dispatchTouchEvent(cancel);
                            } finally {
                                cancel.recycle();
                            }
                            service.requestHideSelf(0);
                            return true;
                        }
                    }
                    resetGesture();
                    break;

                case MotionEvent.ACTION_CANCEL:
                    resetGesture();
                    break;

                default:
                    break;
            }

            return delegate.dispatchTouchEvent(event);
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            return delegate.dispatchKeyEvent(event);
        }

        @Override
        public boolean dispatchKeyShortcutEvent(KeyEvent event) {
            return delegate.dispatchKeyShortcutEvent(event);
        }

        @Override
        public boolean dispatchTrackballEvent(MotionEvent event) {
            return delegate.dispatchTrackballEvent(event);
        }

        @Override
        public boolean dispatchGenericMotionEvent(MotionEvent event) {
            return delegate.dispatchGenericMotionEvent(event);
        }

        @Override
        public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) {
            return delegate.dispatchPopulateAccessibilityEvent(event);
        }

        @Nullable
        @Override
        public View onCreatePanelView(int featureId) {
            return delegate.onCreatePanelView(featureId);
        }

        @Override
        public boolean onCreatePanelMenu(int featureId, @NonNull Menu menu) {
            return delegate.onCreatePanelMenu(featureId, menu);
        }

        @Override
        public boolean onPreparePanel(int featureId, @Nullable View view, @NonNull Menu menu) {
            return delegate.onPreparePanel(featureId, view, menu);
        }

        @Override
        public boolean onMenuOpened(int featureId, @NonNull Menu menu) {
            return delegate.onMenuOpened(featureId, menu);
        }

        @Override
        public boolean onMenuItemSelected(int featureId, @NonNull MenuItem item) {
            return delegate.onMenuItemSelected(featureId, item);
        }

        @Override
        public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) {
            delegate.onWindowAttributesChanged(attrs);
        }

        @Override
        public void onContentChanged() {
            delegate.onContentChanged();
        }

        @Override
        public void onWindowFocusChanged(boolean hasFocus) {
            delegate.onWindowFocusChanged(hasFocus);
        }

        @Override
        public void onAttachedToWindow() {
            delegate.onAttachedToWindow();
        }

        @Override
        public void onDetachedFromWindow() {
            delegate.onDetachedFromWindow();
        }

        @Override
        public void onPanelClosed(int featureId, @NonNull Menu menu) {
            delegate.onPanelClosed(featureId, menu);
        }

        @Override
        public boolean onSearchRequested() {
            return delegate.onSearchRequested();
        }

        @Override
        public boolean onSearchRequested(SearchEvent searchEvent) {
            return delegate.onSearchRequested(searchEvent);
        }

        @Nullable
        @Override
        public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) {
            return delegate.onWindowStartingActionMode(callback);
        }

        @Nullable
        @Override
        public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) {
            return delegate.onWindowStartingActionMode(callback, type);
        }

        @Override
        public void onActionModeStarted(ActionMode mode) {
            delegate.onActionModeStarted(mode);
        }

        @Override
        public void onActionModeFinished(ActionMode mode) {
            delegate.onActionModeFinished(mode);
        }

        @Override
        public void onProvideKeyboardShortcuts(
                List<KeyboardShortcutGroup> data,
                @Nullable Menu menu,
                int deviceId) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                delegate.onProvideKeyboardShortcuts(data, menu, deviceId);
            }
        }

        @Override
        public void onPointerCaptureChanged(boolean hasCapture) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                delegate.onPointerCaptureChanged(hasCapture);
            }
        }
    }
}
