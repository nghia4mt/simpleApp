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
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import app.morphe.extension.gboard.settings.GboardSettings;

public class LiquidThemeTest {

    private Context fakeContext;

    @Before
    public void setUp() {
        HonorLiquidGlass.resetForTest();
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
}
