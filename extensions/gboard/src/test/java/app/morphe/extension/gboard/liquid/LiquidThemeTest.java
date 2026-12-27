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

    @Before
    public void setUp() {
        HonorLiquidGlass.resetForTest();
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

        LiquidGlassDrawable accentKey = new LiquidGlassDrawable(
                LiquidGlassDrawable.SurfaceKind.ACCENT_KEY, true, 32f, 2f, 0xFF4C8DF6);
        assertEquals(0x804C8DF6, accentKey.getFillTopColor());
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

    private static final class RecordingBackend implements HonorLiquidGlass.Backend {
        int windowBlurEnableCalls;
        int windowBlurClearCalls;
        int viewGlassCalls;
        int viewGlassClearCalls;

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
            return true;
        }

        @Override
        public void clearViewGlass(View view) {
            viewGlassClearCalls++;
        }
    }

    private static final class TestView extends FrameLayout {
        private final Map<Integer, Object> tags = new HashMap<>();
        private final List<OnAttachStateChangeListener> attachListeners = new ArrayList<>();
        int testWidth;
        int testHeight;
        int testLocX;
        int testLocY;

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
