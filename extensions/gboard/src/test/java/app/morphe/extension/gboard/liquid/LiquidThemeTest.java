package app.morphe.extension.gboard.liquid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.gboard.settings.GboardSettings;

public class LiquidThemeTest {

    private Context fakeContext;
    private int testDisplayHeight;

    @Before
    public void setUp() {
        HonorLiquidGlass.resetForTest();
        testDisplayHeight = 0;
        LiquidThemeRuntime.setViewMetricsForTest(new LiquidThemeRuntime.ViewMetrics() {
            @Override
            public int getWidth(View view) {
                return view instanceof TestView ? ((TestView) view).testWidth : view.getWidth();
            }

            @Override
            public int getHeight(View view) {
                return view instanceof TestView ? ((TestView) view).testHeight : view.getHeight();
            }

            @Override
            public void getLocationInWindow(View view, int[] outLocation) {
                if (view instanceof TestView) {
                    TestView tv = (TestView) view;
                    outLocation[0] = tv.testLocX;
                    outLocation[1] = tv.testLocY;
                }
            }

            @Override
            public int getDisplayHeight(Context context) {
                return testDisplayHeight;
            }

            @Override
            public int getPaddingLeft(View view) {
                return view instanceof TestView ? ((TestView) view).testPadLeft : view.getPaddingLeft();
            }

            @Override
            public int getPaddingTop(View view) {
                return view instanceof TestView ? ((TestView) view).testPadTop : view.getPaddingTop();
            }

            @Override
            public int getPaddingRight(View view) {
                return view instanceof TestView ? ((TestView) view).testPadRight : view.getPaddingRight();
            }

            @Override
            public int getPaddingBottom(View view) {
                return view instanceof TestView ? ((TestView) view).testPadBottom : view.getPaddingBottom();
            }
        });
        final Map<String, Object> store = new HashMap<>();
        final SharedPreferences.Editor editor = (SharedPreferences.Editor) java.lang.reflect.Proxy.newProxyInstance(
                SharedPreferences.Editor.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.Editor.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "putBoolean":
                        case "putString":
                        case "putInt":
                        case "putLong":
                            store.put((String) args[0], args[1]);
                            return proxy;
                        case "remove":
                            store.remove((String) args[0]);
                            return proxy;
                        case "clear":
                            store.clear();
                            return proxy;
                        case "commit":
                            return true;
                        default:
                            return null;
                    }
                }
        );
        final SharedPreferences prefs = (SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(
                SharedPreferences.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "edit":
                            return editor;
                        case "getBoolean":
                        case "getString":
                        case "getInt":
                        case "getLong":
                            return store.containsKey(args[0]) ? store.get(args[0]) : args[1];
                        case "contains":
                            return store.containsKey(args[0]);
                        default:
                            return null;
                    }
                }
        );
        fakeContext = new ContextWrapper(null) {
            @Override
            public Context getApplicationContext() {
                return this;
            }

            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return prefs;
            }

            @Override
            public Context createDeviceProtectedStorageContext() {
                return this;
            }
        };
    }

    @After
    public void tearDown() {
        LiquidThemeRuntime.setViewMetricsForTest(null);
        HonorLiquidGlass.resetForTest();
    }

    @Test
    public void honorProbeFailsSafeToFalseOnNonHonorJvm() {
        assertFalse(HonorLiquidGlass.isAvailable());
        assertFalse(HonorLiquidGlass.applyViewGlass(
                null, LiquidGlassDrawable.SurfaceKind.BODY, null, 20f, false, 0xFF1A73E8));
        assertFalse(HonorLiquidGlass.applyWindowBlur(null, false, false, null, 20f));
        HonorLiquidGlass.clearViewGlass(null);
    }

    @Test
    public void liquidSettingDefaultsTrueAndPersistsToggle() {
        assertFalse(LiquidThemeRuntime.isPatchActive());
        assertFalse(LiquidThemeRuntime.isEnabled(fakeContext));

        assertTrue(GboardSettings.isLiquidThemeEnabled(fakeContext));
        GboardSettings.setLiquidThemeEnabled(fakeContext, false);
        assertFalse(GboardSettings.isLiquidThemeEnabled(fakeContext));
        GboardSettings.setLiquidThemeEnabled(fakeContext, true);
        assertTrue(GboardSettings.isLiquidThemeEnabled(fakeContext));
    }

    @Test
    public void fallbackDrawablesAdaptToLightAndDarkThemes() {
        LiquidGlassDrawable lightBody = new LiquidGlassDrawable(
                LiquidGlassDrawable.SurfaceKind.BODY, false, 40f, 2f, 0xFF1A73E8);
        LiquidGlassDrawable darkBody = new LiquidGlassDrawable(
                LiquidGlassDrawable.SurfaceKind.BODY, true, 40f, 2f, 0xFF4C8DF6);

        assertEquals(PixelFormat.TRANSLUCENT, lightBody.getOpacity());
        assertEquals(PixelFormat.TRANSLUCENT, darkBody.getOpacity());
        assertFalse(lightBody.isStateful());
        assertFalse(lightBody.isDark());
        assertTrue(darkBody.isDark());
        assertTrue(lightBody.getFillTopColor() != darkBody.getFillTopColor());

        LiquidGlassDrawable key = new LiquidGlassDrawable(
                LiquidGlassDrawable.SurfaceKind.KEY, false, 20f, 2f, 0xFF1A73E8);
        assertTrue(key.isStateful());
        assertTrue(key.onStateChange(new int[]{android.R.attr.state_pressed}));
        assertFalse(key.onStateChange(new int[]{android.R.attr.state_pressed}));
        assertTrue(key.onStateChange(new int[0]));

        LiquidGlassDrawable darkAccentKey = new LiquidGlassDrawable(
                LiquidGlassDrawable.SurfaceKind.ACCENT_KEY, true, 30f, 2f, 0xFF3A82F7);
        assertEquals(0xCC3A82F7, darkAccentKey.getFillTopColor());
        assertEquals(0xA83A82F7, darkAccentKey.getFillBottomColor());

        LiquidGlassDrawable lightAccentKey = new LiquidGlassDrawable(
                LiquidGlassDrawable.SurfaceKind.ACCENT_KEY, false, 30f, 2f, 0xFF0A7CFF);
        assertEquals(0xD90A7CFF, lightAccentKey.getFillTopColor());
        assertEquals(0xBA0A7CFF, lightAccentKey.getFillBottomColor());
    }

    @Test
    public void runtimeHandlesNullViewsAndSwallowChecksSafely() {
        LiquidThemeRuntime.onInputViewAttached(null);
        LiquidThemeRuntime.onKeyAttached(null);
        LiquidThemeRuntime.onPopupAttached(null);
        assertFalse(LiquidThemeRuntime.shouldSwallowKeyBackground(null, new ColorDrawable(Color.WHITE)));

        LiquidGlassDrawable glass = new LiquidGlassDrawable(
                LiquidGlassDrawable.SurfaceKind.KEY, false, 20f, 2f, 0xFF1A73E8);
        View dummy = new FrameLayout(fakeContext);
        assertFalse(LiquidThemeRuntime.shouldSwallowKeyBackground(dummy, glass));
        assertNotNull(glass);
    }

    @Test
    public void applyWindowBlurRefusesNullOrEmptyBounds() {
        RecordingBackend backend = new RecordingBackend();
        HonorLiquidGlass.setBackendForTest(backend);
        TestView root = new TestView(fakeContext, 1256, 1132, 0, 1509);

        assertFalse(HonorLiquidGlass.applyWindowBlur(root, false, false, null, 20f));
        assertFalse(HonorLiquidGlass.applyWindowBlur(root, false, false, new RectF(), 20f));
        assertEquals(0, backend.windowBlurEnableCalls);

        RectF validBounds = new RectF();
        validBounds.left = 0f;
        validBounds.top = 1509f;
        validBounds.right = 1256f;
        validBounds.bottom = 2641f;
        assertTrue(HonorLiquidGlass.applyWindowBlur(root, false, false, validBounds, 20f));
        assertEquals(1, backend.windowBlurEnableCalls);
    }

    @Test
    public void rootAndPopupNeverEnableFullWindowBlurAndClearStaleWindowGlassOnce() {
        RecordingBackend backend = new RecordingBackend();
        HonorLiquidGlass.setBackendForTest(backend);
        GboardSettings.setLiquidThemeEnabled(fakeContext, true);

        TestView root = new TestView(fakeContext, 1256, 1132, 0, 1509);
        LiquidThemeRuntime.onInputViewAttached(root);

        assertEquals(0, backend.windowBlurEnableCalls);
        assertEquals(1, backend.windowBlurClearCalls);
        assertEquals(1, backend.viewGlassCalls);

        // Repeated calls with identical geometry/state must not re-invoke HnMaterialManager.
        LiquidThemeRuntime.applyToRoot(root);
        LiquidThemeRuntime.applyToRoot(root);
        LiquidThemeRuntime.applyToRoot(root);
        assertEquals(0, backend.windowBlurEnableCalls);
        assertEquals(1, backend.windowBlurClearCalls);
        assertEquals(1, backend.viewGlassCalls);

        // Layout resize updates view glass once, still never enabling window blur.
        root.setTestGeometry(1256, 1200, 0, 1441);
        LiquidThemeRuntime.applyToRoot(root);
        assertEquals(0, backend.windowBlurEnableCalls);
        assertEquals(1, backend.windowBlurClearCalls);
        assertEquals(2, backend.viewGlassCalls);

        // Popup also uses view-scoped glass only and avoids re-applying unchanged state.
        TestView popup = new TestView(fakeContext, 300, 180, 100, 1600);
        LiquidThemeRuntime.onPopupAttached(popup);
        LiquidThemeRuntime.applyPopupStyle(popup);
        assertEquals(0, backend.windowBlurEnableCalls);
        assertEquals(2, backend.windowBlurClearCalls);
        assertEquals(3, backend.viewGlassCalls);

        // Detach cleans up window blur and resets cached signature for the next attach.
        root.dispatchDetach();
        assertEquals(3, backend.windowBlurClearCalls);
        LiquidThemeRuntime.onInputViewAttached(root);
        assertEquals(0, backend.windowBlurEnableCalls);
        assertEquals(4, backend.windowBlurClearCalls);
        assertEquals(4, backend.viewGlassCalls);
    }

    @Test
    public void disablingLiquidThemeClearsGlassWithoutSpammingOnRepeatedCalls() {
        RecordingBackend backend = new RecordingBackend();
        HonorLiquidGlass.setBackendForTest(backend);
        GboardSettings.setLiquidThemeEnabled(fakeContext, true);

        TestView root = new TestView(fakeContext, 1256, 1132, 0, 1509);
        LiquidThemeRuntime.onInputViewAttached(root);
        assertEquals(1, backend.viewGlassCalls);
        assertEquals(1, backend.windowBlurClearCalls);

        GboardSettings.setLiquidThemeEnabled(fakeContext, false);
        LiquidThemeRuntime.onInputViewAttached(root);
        LiquidThemeRuntime.onInputViewAttached(root);
        assertEquals(0, backend.windowBlurEnableCalls);
        assertEquals(1, backend.windowBlurClearCalls);
        assertEquals(1, backend.viewGlassClearCalls);
    }

    @Test
    public void fullScreenInputViewIsSkippedAndOnlyKeyboardContainerGetsBodyGlass() {
        RecordingBackend backend = new RecordingBackend();
        HonorLiquidGlass.setBackendForTest(backend);
        GboardSettings.setLiquidThemeEnabled(fakeContext, true);
        testDisplayHeight = 2641;

        assertTrue(LiquidThemeRuntime.isFullScreenWrapper(2641, 2641));
        assertTrue(LiquidThemeRuntime.isFullScreenWrapper(1849, 2641));
        assertFalse(LiquidThemeRuntime.isFullScreenWrapper(1848, 2641));
        assertFalse(LiquidThemeRuntime.isFullScreenWrapper(2641, 0));

        // Simulate Gboard 18.8.4 hierarchy: full-screen InputView -> full-screen wrapper -> keyboard body.
        TestView inputView = new TestView(fakeContext, 1256, 2641, 0, 0);
        TestView fullWrapper = new TestView(fakeContext, 1256, 2641, 0, 0);
        TestView keyboardBody = new TestView(fakeContext, 1256, 1132, 0, 1509);
        TestView keyRow = new TestView(fakeContext, 1256, 180, 0, 2400);
        SoftKeyView letterKey = new SoftKeyView(fakeContext, 110, 140, 20, 2400, null);
        keyRow.addTestChild(letterKey);
        keyboardBody.addTestChild(keyRow);
        fullWrapper.addTestChild(keyboardBody);
        inputView.addTestChild(fullWrapper);

        LiquidThemeRuntime.onInputViewAttached(inputView);

        assertEquals(0, backend.windowBlurEnableCalls);
        assertFalse("InputView full-screen root must never receive BODY glass",
                backend.styledViews.contains(inputView));
        assertFalse("Full-screen inner wrapper must never receive BODY glass",
                backend.styledViews.contains(fullWrapper));
        assertTrue("Real keyboard body container must receive BODY glass",
                backend.styledViews.contains(keyboardBody));
        assertEquals(LiquidGlassDrawable.SurfaceKind.BODY, backend.lastKindByView.get(keyboardBody));
        assertEquals(LiquidGlassDrawable.SurfaceKind.KEY, backend.lastKindByView.get(letterKey));
    }

    @Test
    public void fullScreenInputViewWithoutReadyBodyContainerStaysTransparent() {
        RecordingBackend backend = new RecordingBackend();
        HonorLiquidGlass.setBackendForTest(backend);
        GboardSettings.setLiquidThemeEnabled(fakeContext, true);
        testDisplayHeight = 2641;

        TestView inputView = new TestView(fakeContext, 1256, 2641, 0, 0);
        TestView fullWrapper = new TestView(fakeContext, 1256, 2641, 0, 0);
        inputView.addTestChild(fullWrapper);

        LiquidThemeRuntime.onInputViewAttached(inputView);

        assertEquals(0, backend.viewGlassCalls);
        assertFalse(inputView.getBackground() instanceof LiquidGlassDrawable);
    }

    @Test
    public void accentEnterKeyMatchesRegularKeyBoundsAndRadiusAndClearsDuplicateChildBackground() {
        RecordingBackend backend = new RecordingBackend();
        HonorLiquidGlass.setBackendForTest(backend);
        GboardSettings.setLiquidThemeEnabled(fakeContext, true);

        TestView childBgView = new TestView(fakeContext, 120, 120, 0, 0);
        childBgView.setBackground(new ColorDrawable(Color.BLUE));

        SoftKeyView dotKey = new SoftKeyView(fakeContext, 110, 132, 978, 2400, ".");
        SoftKeyView enterKey = new SoftKeyView(fakeContext, 168, 132, 1088, 2400, "Enter");
        enterKey.setTestPadding(18, 10, 22, 14);
        enterKey.addTestChild(childBgView);

        LiquidThemeRuntime.onKeyAttached(dotKey);
        LiquidThemeRuntime.onKeyAttached(enterKey);

        assertEquals(2, backend.viewGlassCalls);
        assertEquals(LiquidGlassDrawable.SurfaceKind.KEY, backend.lastKindByView.get(dotKey));
        assertEquals(LiquidGlassDrawable.SurfaceKind.ACCENT_KEY, backend.lastKindByView.get(enterKey));

        RectF dotBounds = backend.lastBoundsByView.get(dotKey);
        RectF enterBounds = backend.lastBoundsByView.get(enterKey);
        assertNotNull(dotBounds);
        assertNotNull(enterBounds);
        // Shared symmetric insets (3dp horizontal = 9px, 4dp vertical = 12px on 3x fallback density).
        assertEquals(9f, enterBounds.left, 0.5f);
        assertEquals(12f, enterBounds.top, 0.5f);
        assertEquals(159f, enterBounds.right, 0.5f);
        assertEquals(120f, enterBounds.bottom, 0.5f);
        assertEquals(dotBounds.left, enterBounds.left, 0.5f);
        assertEquals(dotBounds.top, enterBounds.top, 0.5f);
        assertEquals(dotBounds.bottom, enterBounds.bottom, 0.5f);
        assertEquals(backend.lastRadiusByView.get(dotKey), backend.lastRadiusByView.get(enterKey), 0.5f);
        // Duplicate child background must be cleared so only one rounded rect renders.
        assertEquals(null, childBgView.getBackground());
    }

    @Test
    public void accentEnterKeyFallbackDrawableMatchesRegularKeyGeometry() {
        // Honor backend unavailable -> software LiquidGlassDrawable fallback.
        GboardSettings.setLiquidThemeEnabled(fakeContext, true);

        SoftKeyView dotKey = new SoftKeyView(fakeContext, 110, 132, 978, 2400, ".");
        SoftKeyView enterKey = new SoftKeyView(fakeContext, 168, 132, 1088, 2400, "Enter");
        enterKey.setTestPadding(18, 10, 22, 14);
        LiquidThemeRuntime.onKeyAttached(dotKey);
        LiquidThemeRuntime.onKeyAttached(enterKey);

        Drawable dotBg = dotKey.getBackground();
        Drawable enterBg = enterKey.getBackground();
        assertTrue(dotBg instanceof LiquidGlassDrawable);
        assertTrue(enterBg instanceof LiquidGlassDrawable);
        LiquidGlassDrawable dotGlass = (LiquidGlassDrawable) dotBg;
        LiquidGlassDrawable enterGlass = (LiquidGlassDrawable) enterBg;

        assertEquals(LiquidGlassDrawable.SurfaceKind.ACCENT_KEY, enterGlass.getKind());
        assertFalse(enterGlass.isPillShape());
        assertEquals(dotGlass.isPillShape(), enterGlass.isPillShape());
        assertEquals(dotGlass.getCornerRadiusPx(), enterGlass.getCornerRadiusPx(), 0.5f);
        assertEquals(dotGlass.getInsetLeftPx(), enterGlass.getInsetLeftPx());
        assertEquals(dotGlass.getInsetTopPx(), enterGlass.getInsetTopPx());
        assertEquals(dotGlass.getInsetRightPx(), enterGlass.getInsetRightPx());
        assertEquals(dotGlass.getInsetBottomPx(), enterGlass.getInsetBottomPx());
        assertEquals(9, enterGlass.getInsetLeftPx());
        assertEquals(12, enterGlass.getInsetTopPx());
        assertEquals(9, enterGlass.getInsetRightPx());
        assertEquals(12, enterGlass.getInsetBottomPx());
    }

    @Test
    public void computeKeyBoundsClampsTinyKeysSafely() {
        RectF bounds = LiquidThemeRuntime.computeKeyBounds(20, 24, 9, 12);
        // Clamped to size / 4 so at least half the key remains visible.
        assertEquals(5f, bounds.left, 0.5f);
        assertEquals(6f, bounds.top, 0.5f);
        assertEquals(15f, bounds.right, 0.5f);
        assertEquals(18f, bounds.bottom, 0.5f);
    }

    private static final class RecordingBackend implements HonorLiquidGlass.Backend {
        int windowBlurEnableCalls;
        int windowBlurClearCalls;
        int viewGlassCalls;
        int viewGlassClearCalls;
        final List<View> styledViews = new ArrayList<>();
        final Map<View, LiquidGlassDrawable.SurfaceKind> lastKindByView = new HashMap<>();
        final Map<View, RectF> lastBoundsByView = new HashMap<>();
        final Map<View, Float> lastRadiusByView = new HashMap<>();

        @Override
        public boolean applyWindowBlur(
                View anchorView, boolean dark, boolean popup, RectF shapeBounds, float radiusPx) {
            windowBlurEnableCalls++;
            return true;
        }

        @Override
        public boolean clearWindowBlur(View anchorView) {
            windowBlurClearCalls++;
            return true;
        }

        @Override
        public boolean applyViewGlass(
                View view,
                LiquidGlassDrawable.SurfaceKind kind,
                RectF localBounds,
                float cornerRadiusPx,
                boolean dark,
                int accentColor) {
            viewGlassCalls++;
            styledViews.add(view);
            lastKindByView.put(view, kind);
            lastBoundsByView.put(view, localBounds);
            lastRadiusByView.put(view, cornerRadiusPx);
            return true;
        }

        @Override
        public void clearViewGlass(View view) {
            viewGlassClearCalls++;
        }
    }

    static class TestView extends FrameLayout {
        private final Map<Integer, Object> tags = new HashMap<>();
        private final List<OnAttachStateChangeListener> attachListeners = new ArrayList<>();
        private final List<View> testChildren = new ArrayList<>();
        private Drawable testBackground;
        private CharSequence testContentDescription;
        int testWidth;
        int testHeight;
        int testLocX;
        int testLocY;
        int testPadLeft;
        int testPadTop;
        int testPadRight;
        int testPadBottom;

        TestView(Context context, int width, int height, int locX, int locY) {
            super(context);
            this.testWidth = width;
            this.testHeight = height;
            this.testLocX = locX;
            this.testLocY = locY;
        }

        void setTestGeometry(int width, int height, int locX, int locY) {
            this.testWidth = width;
            this.testHeight = height;
            this.testLocX = locX;
            this.testLocY = locY;
        }

        void setTestPadding(int left, int top, int right, int bottom) {
            this.testPadLeft = left;
            this.testPadTop = top;
            this.testPadRight = right;
            this.testPadBottom = bottom;
        }

        void setTestContentDescription(CharSequence desc) {
            this.testContentDescription = desc;
        }

        void addTestChild(View child) {
            testChildren.add(child);
        }

        @Override
        public int getChildCount() {
            return testChildren.size();
        }

        @Override
        public View getChildAt(int index) {
            return testChildren.get(index);
        }

        @Override
        public int getVisibility() {
            return View.VISIBLE;
        }

        @Override
        public CharSequence getContentDescription() {
            return testContentDescription;
        }

        @Override
        public void setBackground(Drawable background) {
            this.testBackground = background;
        }

        @Override
        public Drawable getBackground() {
            return testBackground;
        }

        @Override
        public Object getTag(int key) {
            return tags.get(key);
        }

        @Override
        public void setTag(int key, Object tag) {
            if (tag == null) {
                tags.remove(key);
            } else {
                tags.put(key, tag);
            }
        }

        @Override
        public void addOnAttachStateChangeListener(OnAttachStateChangeListener listener) {
            attachListeners.add(listener);
        }

        void dispatchDetach() {
            for (OnAttachStateChangeListener listener : new ArrayList<>(attachListeners)) {
                listener.onViewDetachedFromWindow(this);
            }
        }
    }
}

final class SoftKeyView extends LiquidThemeTest.TestView {
    SoftKeyView(Context context, int width, int height, int locX, int locY, CharSequence contentDesc) {
        super(context, width, height, locX, locY);
        setTestContentDescription(contentDesc);
    }
}
