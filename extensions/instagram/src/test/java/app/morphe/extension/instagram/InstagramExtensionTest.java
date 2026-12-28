package app.morphe.extension.instagram;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.view.Window;
import android.view.WindowManager;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.shared.Utils;

public class InstagramExtensionTest {

    private static final int FLAG_SECURE = WindowManager.LayoutParams.FLAG_SECURE;
    private static final int FLAG_KEEP_SCREEN_ON = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;

    @BeforeClass
    public static void initFakeContext() {
        Map<String, Object> store = new HashMap<>();
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
                SharedPreferences.Editor.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.Editor.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "putBoolean":
                        case "putString":
                        case "putInt":
                        case "putLong":
                        case "putFloat":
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
        SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(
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
                        case "getFloat":
                            return store.containsKey(args[0]) ? store.get(args[0]) : args[1];
                        case "contains":
                            return store.containsKey(args[0]);
                        case "getAll":
                            return new HashMap<>(store);
                        default:
                            return null;
                    }
                }
        );
        Context fakeContext = new ContextWrapper(null) {
            @Override
            public Context getApplicationContext() {
                return this;
            }

            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return prefs;
            }

            @Override
            public String getPackageName() {
                return "com.instagram.android";
            }

            @Override
            public android.content.pm.ApplicationInfo getApplicationInfo() {
                android.content.pm.ApplicationInfo info = new android.content.pm.ApplicationInfo();
                info.packageName = "com.instagram.android";
                info.processName = "com.instagram.android";
                return info;
            }
        };
        Utils.setContext(fakeContext);
    }

    @Before
    public void resetFlags() {
        InstagramHooks.homeFeedFiltered = false;
        Settings.ALLOW_SCREENSHOTS.save(true);
        Settings.HIDE_HOME_FEED.save(true);
    }

    @Test
    public void hooksAreSafeBeforeContextIsSet() throws Exception {
        Field contextField = Utils.class.getDeclaredField("context");
        contextField.setAccessible(true);
        Object previous = contextField.get(null);
        try {
            contextField.set(null, null);
            assertFalse(Utils.isContextSet());

            InstagramHooks.initContext(null);
            assertTrue(InstagramHooks.allowScreenshots());
            assertTrue(InstagramHooks.hideHomeFeed());
            assertNull(InstagramHooks.filterHomeFeedItem(new Object()));
            assertEquals(0, InstagramHooks.feedHasNextPage(1));
            Object post = new Object();
            assertSame(post, InstagramHooks.filterSuggestedFeedItem(post));
            assertSame(post, InstagramHooks.filterSuggestedUsersUnit(post));
            List<Object> stories = java.util.Collections.singletonList(post);
            assertSame(stories, InstagramHooks.filterStrangerStories(stories, null));
        } finally {
            contextField.set(null, previous);
        }
    }

    @Test
    public void settingsStatusDefaultsAreFalseUntilPatched() {
        assertFalse(SettingsStatus.allowScreenshots());
        assertFalse(SettingsStatus.hideHomeFeed());
        assertFalse(SettingsStatus.downloadReel());
        assertFalse(SettingsStatus.downloadStory());
        assertFalse(SettingsStatus.downloadVideo());
        assertFalse(SettingsStatus.downloadVoiceMessages());
        assertFalse(SettingsStatus.cleanUpReels());
        assertFalse(SettingsStatus.hideReelsTab());
        assertFalse(SettingsStatus.hideSuggestedAccounts());
        assertFalse(SettingsStatus.hideStrangerStories());
    }

    @Test
    public void defaultSettingsEnableBothPhase1Features() {
        assertTrue(Settings.ALLOW_SCREENSHOTS.defaultValue);
        assertTrue(Settings.HIDE_HOME_FEED.defaultValue);
        assertTrue(Settings.DOWNLOAD_REEL.defaultValue);
        assertTrue(Settings.DOWNLOAD_STORY.defaultValue);
        assertTrue(Settings.DOWNLOAD_VIDEO.defaultValue);
        assertTrue(Settings.DOWNLOAD_VOICE_MESSAGES.defaultValue);
        assertTrue(Settings.REELS_HIDE_FOLLOW_BUTTON.defaultValue);
        assertTrue(Settings.REELS_HIDE_PROMO_PILLS.defaultValue);
        assertTrue(Settings.REELS_HIDE_CAMERA_BUTTON.defaultValue);
        assertTrue(Settings.REELS_HIDE_SOCIAL_OVERLAYS.defaultValue);
        assertTrue(Settings.HIDE_REELS_TAB.defaultValue);
        assertTrue(Settings.HIDE_SUGGESTED_ACCOUNTS.defaultValue);
        assertTrue(Settings.HIDE_STRANGER_STORIES.defaultValue);
        assertTrue(InstagramHooks.allowScreenshots());
        assertTrue(InstagramHooks.hideHomeFeed());
        assertTrue(InstagramHooks.downloadReel());
        assertTrue(InstagramHooks.downloadStory());
        assertTrue(InstagramHooks.downloadVideo());
        assertTrue(InstagramHooks.downloadVoiceMessages());
    }

    @Test
    public void windowFlagsStripFlagSecureWhenEnabledAndRestoreWhenDisabled() {
        RecordingWindow window = new RecordingWindow();
        try {
            InstagramHooks.setWindowFlags(window, FLAG_SECURE | FLAG_KEEP_SCREEN_ON, FLAG_SECURE | FLAG_KEEP_SCREEN_ON);
            assertEquals(FLAG_KEEP_SCREEN_ON, window.lastFlags);
            assertEquals(FLAG_SECURE | FLAG_KEEP_SCREEN_ON, window.lastMask);

            InstagramHooks.addWindowFlags(window, FLAG_SECURE | FLAG_KEEP_SCREEN_ON);
            assertEquals(FLAG_KEEP_SCREEN_ON, window.lastAddedFlags);

            assertTrue(Settings.ALLOW_SCREENSHOTS.save(false));
            InstagramHooks.setWindowFlags(window, FLAG_SECURE | FLAG_KEEP_SCREEN_ON, FLAG_SECURE | FLAG_KEEP_SCREEN_ON);
            assertEquals(FLAG_SECURE | FLAG_KEEP_SCREEN_ON, window.lastFlags);

            InstagramHooks.addWindowFlags(window, FLAG_SECURE | FLAG_KEEP_SCREEN_ON);
            assertEquals(FLAG_SECURE | FLAG_KEEP_SCREEN_ON, window.lastAddedFlags);
        } finally {
            Settings.ALLOW_SCREENSHOTS.save(true);
        }

        // Null windows must be ignored cleanly.
        InstagramHooks.setWindowFlags(null, FLAG_SECURE, FLAG_SECURE);
        InstagramHooks.addWindowFlags(null, FLAG_SECURE);
    }

    @Test
    public void filterHomeFeedItemEmptiesFeedAndPreventsInfiniteSpinner() {
        Object post = new Object();
        try {
            assertNull(InstagramHooks.filterHomeFeedItem(post));
            assertTrue(InstagramHooks.homeFeedFiltered);
            assertEquals(0, InstagramHooks.feedHasNextPage(1));
            assertEquals(0, InstagramHooks.feedHasNextPage(0));

            assertNull(InstagramHooks.filterHomeFeedItem(null));

            assertTrue(Settings.HIDE_HOME_FEED.save(false));
            assertNotNull(InstagramHooks.filterHomeFeedItem(post));
            assertEquals(1, InstagramHooks.feedHasNextPage(1));
        } finally {
            Settings.HIDE_HOME_FEED.save(true);
        }
    }

    @Test
    public void safeIndexedInsertNeverThrowsOutOfBoundsOnEmptyList() {
        List<Object> list = new ArrayList<>();
        Object header = new Object();

        // When Home feed is hidden and list is empty, out-of-bounds header insert at index 1 is skipped.
        InstagramHooks.safeIndexedInsert(list, 1, header);
        assertTrue(list.isEmpty());

        // When Home feed is shown and list is short, index is clamped safely.
        assertTrue(Settings.HIDE_HOME_FEED.save(false));
        InstagramHooks.safeIndexedInsert(list, 1, header);
        assertEquals(1, list.size());
        assertEquals(header, list.get(0));

        InstagramHooks.safeIndexedInsert(null, 1, header);
    }

    private static final class RecordingWindow extends Window {
        int lastFlags;
        int lastMask;
        int lastAddedFlags;

        RecordingWindow() {
            super(null);
        }

        @Override
        public void setFlags(int flags, int mask) {
            this.lastFlags = flags;
            this.lastMask = mask;
        }

        @Override
        public void addFlags(int flags) {
            this.lastAddedFlags = flags;
        }

        @Override public boolean isFloating() { return false; }
        @Override public void setContentView(int layoutResID) {}
        @Override public void setContentView(android.view.View view) {}
        @Override public void setContentView(android.view.View view, android.view.ViewGroup.LayoutParams params) {}
        @Override public void addContentView(android.view.View view, android.view.ViewGroup.LayoutParams params) {}
        @Override public android.view.View getCurrentFocus() { return null; }
        @Override public android.view.LayoutInflater getLayoutInflater() { return null; }
        @Override public void setTitle(CharSequence title) {}
        @Override public void setTitleColor(int textColor) {}
        @Override public void openPanel(int featureId, android.view.KeyEvent event) {}
        @Override public void closePanel(int featureId) {}
        @Override public void togglePanel(int featureId, android.view.KeyEvent event) {}
        @Override public void invalidatePanelMenu(int featureId) {}
        @Override public boolean performPanelShortcut(int featureId, int keyCode, android.view.KeyEvent event, int flags) { return false; }
        @Override public boolean performPanelIdentifierAction(int featureId, int id, int flags) { return false; }
        @Override public void closeAllPanels() {}
        @Override public boolean performContextMenuIdentifierAction(int id, int flags) { return false; }
        @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {}
        @Override public void setBackgroundDrawable(android.graphics.drawable.Drawable drawable) {}
        @Override public void setFeatureDrawableResource(int featureId, int resId) {}
        @Override public void setFeatureDrawableUri(int featureId, android.net.Uri uri) {}
        @Override public void setFeatureDrawable(int featureId, android.graphics.drawable.Drawable drawable) {}
        @Override public void setFeatureDrawableAlpha(int featureId, int alpha) {}
        @Override public void setFeatureInt(int featureId, int value) {}
        @Override public void takeSurface(android.view.SurfaceHolder.Callback2 callback) {}
        @Override public void takeInputQueue(android.view.InputQueue.Callback callback) {}
        @Override public void takeKeyEvents(boolean get) {}
        @Override public boolean superDispatchKeyEvent(android.view.KeyEvent event) { return false; }
        @Override public boolean superDispatchKeyShortcutEvent(android.view.KeyEvent event) { return false; }
        @Override public boolean superDispatchTouchEvent(android.view.MotionEvent event) { return false; }
        @Override public boolean superDispatchTrackballEvent(android.view.MotionEvent event) { return false; }
        @Override public boolean superDispatchGenericMotionEvent(android.view.MotionEvent event) { return false; }
        @Override public android.view.View getDecorView() { return null; }
        @Override public android.view.View peekDecorView() { return null; }
        @Override public android.os.Bundle saveHierarchyState() { return null; }
        @Override public void restoreHierarchyState(android.os.Bundle savedInstanceState) {}
        @Override protected void onActive() {}
        @Override public android.view.View findViewById(int id) { return null; }
        @Override public void setChildDrawable(int featureId, android.graphics.drawable.Drawable drawable) {}
        @Override public void setChildInt(int featureId, int value) {}
        @Override public boolean isShortcutKey(int keyCode, android.view.KeyEvent event) { return false; }
        @Override public void setVolumeControlStream(int streamType) {}
        @Override public int getVolumeControlStream() { return 0; }
        @Override public int getStatusBarColor() { return 0; }
        @Override public void setStatusBarColor(int color) {}
        @Override public int getNavigationBarColor() { return 0; }
        @Override public void setNavigationBarColor(int color) {}
        @Override public void setDecorCaptionShade(int decorCaptionShade) {}
        @Override public void setResizingCaptionDrawable(android.graphics.drawable.Drawable drawable) {}
    }
}
