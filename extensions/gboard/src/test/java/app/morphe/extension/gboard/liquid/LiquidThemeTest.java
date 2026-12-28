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
import android.widget.ImageView;
import android.widget.TextView;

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
        LiquidThemeRuntime.setForegroundAdapterForTest(new LiquidThemeRuntime.ForegroundAdapter() {
            @Override
            public int getCurrentTextColor(TextView tv) {
                return tv instanceof TestTextView ? ((TestTextView) tv).testColor : tv.getCurrentTextColor();
            }

            @Override
            public Object captureTextColors(TextView tv) {
                return tv instanceof TestTextView ? ((TestTextView) tv).testColor : null;
            }

            @Override
            public void setTextColor(TextView tv, int color) {
                if (tv instanceof TestTextView) {
                    ((TestTextView) tv).testColor = color;
                }
            }

            @Override
            public void restoreTextColors(TextView tv, Object original) {
                if (tv instanceof TestTextView && original instanceof Integer) {
                    ((TestTextView) tv).testColor = (Integer) original;
                }
            }

            @Override
            public Object captureCompoundTint(TextView tv) {
                return tv instanceof TestTextView ? ((TestTextView) tv).testCompoundTint : null;
            }

            @Override
            public boolean matchesCompoundTint(TextView tv, int color) {
                return !(tv instanceof TestTextView) || ((TestTextView) tv).testCompoundTint == color;
            }

            @Override
            public void setCompoundTint(TextView tv, int color) {
                if (tv instanceof TestTextView) {
                    ((TestTextView) tv).testCompoundTint = color;
                }
            }

            @Override
            public void restoreCompoundTint(TextView tv, Object original) {
                if (tv instanceof TestTextView && original instanceof Integer) {
                    ((TestTextView) tv).testCompoundTint = (Integer) original;
                }
            }

            @Override
            public Object captureImageTint(ImageView iv) {
                return iv instanceof TestImageView ? ((TestImageView) iv).lastTintColor : null;
            }

            @Override
            public boolean matchesImageTint(ImageView iv, int color) {
                return !(iv instanceof TestImageView) || ((TestImageView) iv).lastTintColor == color;
            }

            @Override
            public void setImageTint(ImageView iv, int color) {
                if (iv instanceof TestImageView) {
                    ((TestImageView) iv).lastTintColor = color;
                }
            }

            @Override
            public void restoreImageTint(ImageView iv, Object original) {
                if (iv instanceof TestImageView && original instanceof Integer) {
                    ((TestImageView) iv).lastTintColor = (Integer) original;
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
        LiquidThemeRuntime.setForegroundAdapterForTest(null);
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
        assertEquals(0xF5114EB5, darkAccentKey.getFillTopColor());
        assertEquals(0xF20C3E94, darkAccentKey.getFillBottomColor());

        LiquidGlassDrawable lightAccentKey = new LiquidGlassDrawable(
                LiquidGlassDrawable.SurfaceKind.ACCENT_KEY, false, 30f, 2f, 0xFF0A7CFF);
        assertEquals(0xF50B57D0, lightAccentKey.getFillTopColor());
        assertEquals(0xF20946AB, lightAccentKey.getFillBottomColor());

        LiquidGlassDrawable modifierKey = new LiquidGlassDrawable(
                LiquidGlassDrawable.SurfaceKind.MODIFIER_KEY, true, 30f, 2f, 0xFF114EB5);
        assertTrue(modifierKey.isStateful());
        assertTrue(modifierKey.getFillTopColor() != darkBody.getFillTopColor());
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

    /**
     * Proves configured palette contrast values over worst-case black/white backdrops when
     * blur is disabled; final composited display pixels still require on-device QA.
     */
    @Test
    public void configuredFallbackPaletteMeetsWorstCaseContrastBaselines() {
        for (boolean dark : new boolean[]{false, true}) {
            int bodyTop = LiquidPalette.fallbackFillTop(LiquidGlassDrawable.SurfaceKind.BODY, dark, 0);
            int bodyBottom = LiquidPalette.fallbackFillBottom(LiquidGlassDrawable.SurfaceKind.BODY, dark, 0);

            LiquidGlassDrawable.SurfaceKind[] kinds = {
                    LiquidGlassDrawable.SurfaceKind.KEY,
                    LiquidGlassDrawable.SurfaceKind.MODIFIER_KEY,
                    LiquidGlassDrawable.SurfaceKind.ACCENT_KEY,
                    LiquidGlassDrawable.SurfaceKind.POPUP
            };
            for (LiquidGlassDrawable.SurfaceKind kind : kinds) {
                int accent = LiquidPalette.accentBaseColor(dark);
                int surfaceTop = LiquidPalette.fallbackFillTop(kind, dark, accent);
                int surfaceBottom = LiquidPalette.fallbackFillBottom(kind, dark, accent);
                int primaryFg = LiquidPalette.foregroundForSurface(kind, dark, false);
                int secondaryFg = LiquidPalette.foregroundForSurface(kind, dark, true);

                for (int body : new int[]{bodyTop, bodyBottom}) {
                    for (int surface : new int[]{surfaceTop, surfaceBottom}) {
                        double primaryRatio = LiquidPalette.worstCaseContrastRatio(primaryFg, surface, body);
                        assertTrue("Primary contrast < 4.5 for " + kind + " dark=" + dark + ": " + primaryRatio,
                                primaryRatio >= LiquidPalette.BASELINE_TEXT_CONTRAST);

                        double secondaryRatio = LiquidPalette.worstCaseContrastRatio(secondaryFg, surface, body);
                        assertTrue("Secondary contrast < 4.5 for " + kind + " dark=" + dark + ": " + secondaryRatio,
                                secondaryRatio >= LiquidPalette.BASELINE_TEXT_CONTRAST);

                        int pressedOverlay = LiquidPalette.fallbackPressedOverlayColor(kind, dark);
                        if (pressedOverlay != 0) {
                            int pressedSurface = LiquidPalette.compositeOver(pressedOverlay, surface);
                            double pressedRatio = LiquidPalette.worstCaseContrastRatio(primaryFg, pressedSurface, body);
                            assertTrue("Pressed contrast < 4.5 for " + kind + " dark=" + dark + ": " + pressedRatio,
                                    pressedRatio >= LiquidPalette.BASELINE_TEXT_CONTRAST);
                        }
                    }
                }
            }

            assertTrue(LiquidPalette.primaryForegroundColor(dark) != LiquidPalette.secondaryForegroundColor(dark));
            int rim = LiquidPalette.fallbackRimColor(LiquidGlassDrawable.SurfaceKind.KEY, dark);
            int keyFace = LiquidPalette.fallbackFillTop(LiquidGlassDrawable.SurfaceKind.KEY, dark, 0);
            int bodyRef = dark ? LiquidPalette.fallbackFillTop(LiquidGlassDrawable.SurfaceKind.BODY, true, 0) : keyFace;
            int rimTarget = dark ? bodyRef : keyFace;
            int rimComp = LiquidPalette.compositeOver(rim, rimTarget);
            double rimRatio = LiquidPalette.contrastRatio(rimComp, rimTarget);
            assertTrue("Key rim non-text contrast < 3.0 dark=" + dark + ": " + rimRatio,
                    rimRatio >= LiquidPalette.BASELINE_NON_TEXT_CONTRAST);
        }
    }

    /**
     * Proves configured HONOR mask/tint palette remains legible even if MagicOS blur renders
     * with reduced or zero backdrop blur, and keeps refraction/dispersion restrained.
     */
    @Test
    public void configuredHonorPaletteMaintainsLegibleBackingAndRestrainedRefraction() {
        for (boolean dark : new boolean[]{false, true}) {
            int accent = LiquidPalette.accentBaseColor(dark);
            int bodyMask = LiquidPalette.honorMaskColor(LiquidGlassDrawable.SurfaceKind.BODY, dark, accent);
            LiquidGlassDrawable.SurfaceKind[] kinds = {
                    LiquidGlassDrawable.SurfaceKind.KEY,
                    LiquidGlassDrawable.SurfaceKind.MODIFIER_KEY,
                    LiquidGlassDrawable.SurfaceKind.ACCENT_KEY,
                    LiquidGlassDrawable.SurfaceKind.POPUP
            };
            for (LiquidGlassDrawable.SurfaceKind kind : kinds) {
                int mask = LiquidPalette.honorMaskColor(kind, dark, accent);
                int primaryFg = LiquidPalette.foregroundForSurface(kind, dark, false);
                int secondaryFg = LiquidPalette.foregroundForSurface(kind, dark, true);
                double primaryRatio = LiquidPalette.worstCaseContrastRatio(primaryFg, mask, bodyMask);
                double secondaryRatio = LiquidPalette.worstCaseContrastRatio(secondaryFg, mask, bodyMask);
                assertTrue("HONOR primary backing contrast < 4.5 for " + kind + " dark=" + dark + ": " + primaryRatio,
                        primaryRatio >= LiquidPalette.BASELINE_TEXT_CONTRAST);
                assertTrue("HONOR secondary backing contrast < 4.5 for " + kind + " dark=" + dark + ": " + secondaryRatio,
                        secondaryRatio >= LiquidPalette.BASELINE_TEXT_CONTRAST);
                assertTrue(LiquidPalette.honorRefraction(kind) <= 0.12f);
                assertTrue(LiquidPalette.honorDispersion(kind) <= 0.05f);
            }
        }
    }

    @Test
    public void keyForegroundStylingAppliesHierarchyAndRevertsOnDisable() {
        GboardSettings.setLiquidThemeEnabled(fakeContext, true);

        TestView inputView = new TestView(fakeContext, 1256, 1132, 0, 1509);
        SoftKeyView letterKey = new SoftKeyView(fakeContext, 110, 132, 20, 2400, "a");
        TestTextView primaryGlyph = new TestTextView(fakeContext, "a", 54f, 0xFF777777);
        TestTextView hintGlyph = new TestTextView(fakeContext, "1", 24f, 0xFF888888);
        letterKey.addTestChild(primaryGlyph);
        letterKey.addTestChild(hintGlyph);

        SoftKeyView shiftKey = new SoftKeyView(fakeContext, 150, 132, 20, 2250, "Shift");
        TestImageView shiftIcon = new TestImageView(fakeContext, 0xFF666666);
        shiftKey.addTestChild(shiftIcon);

        SoftKeyView enterKey = new SoftKeyView(fakeContext, 168, 132, 1088, 2400, "Enter");
        TestImageView enterIcon = new TestImageView(fakeContext, 0xFF1F1F1F);
        enterKey.addTestChild(enterIcon);

        inputView.addTestChild(letterKey);
        inputView.addTestChild(shiftKey);
        inputView.addTestChild(enterKey);

        LiquidThemeRuntime.onInputViewAttached(inputView);

        assertEquals(LiquidPalette.primaryForegroundColor(false), primaryGlyph.testColor);
        assertEquals(LiquidPalette.secondaryForegroundColor(false), hintGlyph.testColor);
        assertEquals(54f, primaryGlyph.getTextSize(), 0.01f);
        assertEquals(24f, hintGlyph.getTextSize(), 0.01f);
        assertEquals("a", letterKey.getContentDescription());

        assertTrue(shiftKey.getBackground() instanceof LiquidGlassDrawable);
        assertEquals(LiquidGlassDrawable.SurfaceKind.MODIFIER_KEY,
                ((LiquidGlassDrawable) shiftKey.getBackground()).getKind());
        assertEquals(LiquidPalette.modifierForegroundColor(false), shiftIcon.lastTintColor);
        assertEquals(LiquidPalette.accentForegroundColor(false), enterIcon.lastTintColor);

        // Popup view also receives defined high-contrast foreground.
        TestView popup = new TestView(fakeContext, 280, 160, 100, 1600);
        TestTextView popupChar = new TestTextView(fakeContext, "á", 56f, 0xFFCCCCCC);
        popup.addTestChild(popupChar);
        LiquidThemeRuntime.onPopupAttached(popup);
        assertEquals(LiquidPalette.popupForegroundColor(false), popupChar.testColor);

        // Toggling Liquid theme off restores original foreground colors cleanly.
        GboardSettings.setLiquidThemeEnabled(fakeContext, false);
        LiquidThemeRuntime.onInputViewAttached(inputView);
        assertEquals(0xFF777777, primaryGlyph.testColor);
        assertEquals(0xFF888888, hintGlyph.testColor);
        assertEquals(0xFF666666, shiftIcon.lastTintColor);
        assertEquals(0xFF1F1F1F, enterIcon.lastTintColor);
    }

    @Test
    public void honorBackendReceivesModifierAndAccentKindsWithFallbackOnFailure() {
        RecordingBackend backend = new RecordingBackend();
        HonorLiquidGlass.setBackendForTest(backend);
        GboardSettings.setLiquidThemeEnabled(fakeContext, true);

        SoftKeyView iconOnlyModifier = new SoftKeyView(fakeContext, 150, 132, 20, 2250, "localized_desc");
        iconOnlyModifier.addTestChild(new TestImageView(fakeContext, 0xFF333333));
        LiquidThemeRuntime.onKeyAttached(iconOnlyModifier);

        assertEquals(LiquidGlassDrawable.SurfaceKind.MODIFIER_KEY, backend.lastKindByView.get(iconOnlyModifier));
        assertEquals(null, iconOnlyModifier.getBackground());

        // When Honor backend rejects a view, runtime gracefully falls back to near-opaque drawable.
        HonorLiquidGlass.setBackendForTest(new HonorLiquidGlass.Backend() {
            @Override
            public boolean applyWindowBlur(View a, boolean d, boolean p, RectF b, float r) {
                return false;
            }

            @Override
            public boolean clearWindowBlur(View a) {
                return true;
            }

            @Override
            public boolean applyViewGlass(
                    View v, LiquidGlassDrawable.SurfaceKind k, RectF b, float r, boolean d, int ac) {
                return false;
            }

            @Override
            public void clearViewGlass(View v) {}
        });
        SoftKeyView fallbackKey = new SoftKeyView(fakeContext, 110, 132, 20, 2400, "q");
        TestTextView qText = new TestTextView(fakeContext, "q", 54f, 0xFF888888);
        fallbackKey.addTestChild(qText);
        LiquidThemeRuntime.onKeyAttached(fallbackKey);
        assertTrue(fallbackKey.getBackground() instanceof LiquidGlassDrawable);
        assertEquals(LiquidPalette.primaryForegroundColor(false), qText.testColor);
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

final class TestTextView extends TextView {
    private final Map<Integer, Object> tags = new HashMap<>();
    private final CharSequence text;
    private final float textSizePx;
    int testColor;
    int testCompoundTint;

    TestTextView(Context context, CharSequence text, float textSizePx, int initialColor) {
        super(context);
        this.text = text;
        this.textSizePx = textSizePx;
        this.testColor = initialColor;
        this.testCompoundTint = initialColor;
    }

    @Override
    public CharSequence getText() {
        return text;
    }

    @Override
    public float getTextSize() {
        return textSizePx;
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
}

final class TestImageView extends ImageView {
    private final Map<Integer, Object> tags = new HashMap<>();
    int lastTintColor;

    TestImageView(Context context, int initialTintColor) {
        super(context);
        this.lastTintColor = initialTintColor;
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
}
