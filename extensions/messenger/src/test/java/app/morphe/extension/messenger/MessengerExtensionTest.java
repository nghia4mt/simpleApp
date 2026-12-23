package app.morphe.extension.messenger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.messenger.settings.Settings;
import app.morphe.extension.messenger.settings.SettingsStatus;
import app.morphe.extension.shared.Utils;

public class MessengerExtensionTest {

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
                            return store.containsKey(args[0]) ? store.get(args[0]) : args[1];
                        case "getString":
                            return store.containsKey(args[0]) ? store.get(args[0]) : args[1];
                        case "getInt":
                            return store.containsKey(args[0]) ? store.get(args[0]) : args[1];
                        case "getLong":
                            return store.containsKey(args[0]) ? store.get(args[0]) : args[1];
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
                return "com.facebook.orca";
            }

            @Override
            public android.content.pm.ApplicationInfo getApplicationInfo() {
                android.content.pm.ApplicationInfo info = new android.content.pm.ApplicationInfo();
                info.packageName = "com.facebook.orca";
                info.processName = "com.facebook.orca";
                return info;
            }
        };
        Utils.setContext(fakeContext);
    }

    static class FakeButton {
        final String tag;

        FakeButton(String tag) {
            this.tag = tag;
        }
    }

    static class FakeHandler {
        static Object lastSession;
        static Object lastHandler;
        static String lastMessageId;

        static void broadcast(Object session, FakeHandler handler, String messageId) {
            lastSession = session;
            lastHandler = handler;
            lastMessageId = messageId;
        }
    }

    @Test
    public void settingsStatusDefaultsAreFalseUntilPatched() {
        assertFalse(SettingsStatus.hideChatAds());
        assertFalse(SettingsStatus.hideReadReceipts());
        assertFalse(SettingsStatus.markReadButton());
        assertFalse(SettingsStatus.hideTypingIndicator());
        assertFalse(SettingsStatus.allowScreenshots());
        assertFalse(SettingsStatus.appearOffline());
    }

    @Test
    public void defaultSettingsEnableAllRequestedFeatures() {
        assertTrue(Settings.HIDE_CHAT_ADS.defaultValue);
        assertTrue(Settings.HIDE_READ_RECEIPTS.defaultValue);
        assertTrue(Settings.MARK_READ_BUTTON.defaultValue);
        assertTrue(Settings.HIDE_TYPING_INDICATOR.defaultValue);
        assertTrue(Settings.ALLOW_SCREENSHOTS.defaultValue);
        assertTrue(Settings.APPEAR_OFFLINE.defaultValue);
        assertTrue(Settings.hideChatAds());
        assertTrue(Settings.hideTyping());
        assertFalse(Settings.outgoingTyping(true));
    }

    @Test
    public void appearOfflineSuppressesPresenceReportingAndCanBeToggledOff() {
        try {
            assertTrue(Settings.APPEAR_OFFLINE.get());
            assertTrue(Settings.appearOffline());
            assertTrue(MessengerHooks.appearOffline());

            // Active/online flags are forced to false while Appear offline is enabled.
            assertFalse(Settings.shouldReportOnline(true));
            assertFalse(MessengerHooks.shouldReportOnline(true));
            assertFalse(Settings.shouldReportOnline(false));
            assertFalse(Settings.isPresenceActive(true));
            assertFalse(MessengerHooks.isPresenceActive(true));
            assertTrue(MessengerHooks.suppressActiveStatus(true));
            assertFalse(MessengerHooks.suppressActiveStatus(false));

            // Presence topics are dropped, unrelated topics pass through.
            assertNull(Settings.filterPresenceTopic("/t_p"));
            assertNull(MessengerHooks.filterPresenceTopic("/t_p"));
            assertNull(Settings.filterPresenceTopic("/orca_presence/topic"));
            assertNull(MessengerHooks.filterPresenceTopic("/orca_presence/topic"));
            assertNull(MessengerHooks.filterPresenceTopic("presence_state"));
            assertNull(MessengerHooks.filterPresenceTopic("active_status"));
            assertEquals("/messaging/thread", Settings.filterPresenceTopic("/messaging/thread"));
            assertEquals("/messaging/thread", MessengerHooks.filterPresenceTopic("/messaging/thread"));
            assertNull(Settings.filterPresenceTopic(null));
            assertNull(MessengerHooks.filterPresenceTopic(null));

            assertTrue(Settings.APPEAR_OFFLINE.save(false));
            assertFalse(Settings.appearOffline());
            assertFalse(MessengerHooks.appearOffline());
            assertTrue(Settings.shouldReportOnline(true));
            assertTrue(MessengerHooks.shouldReportOnline(true));
            assertFalse(MessengerHooks.shouldReportOnline(false));
            assertTrue(Settings.isPresenceActive(true));
            assertTrue(MessengerHooks.isPresenceActive(true));
            assertFalse(MessengerHooks.suppressActiveStatus(true));
            assertEquals("/t_p", Settings.filterPresenceTopic("/t_p"));
            assertEquals("/t_p", MessengerHooks.filterPresenceTopic("/t_p"));
        } finally {
            Settings.APPEAR_OFFLINE.save(true);
        }
        assertTrue(MessengerHooks.appearOffline());
        assertFalse(MessengerHooks.shouldReportOnline(true));
        assertNull(MessengerHooks.filterPresenceTopic("/t_p"));
    }

    @Test
    public void allowScreenshotsStripsSecureFlagAndCanBeToggledOff() {
        int secure = 0x00002000; // WindowManager.LayoutParams.FLAG_SECURE
        int other = 0x00000200;  // WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
        try {
            assertTrue(Settings.ALLOW_SCREENSHOTS.get());
            assertTrue(Settings.allowScreenshots());
            assertEquals(other, Settings.withoutSecureFlag(secure | other));
            assertEquals(other, MessengerHooks.withoutSecureFlag(secure | other));
            assertEquals(other | 0x01000000, MessengerHooks.withoutSecureFlag(secure | other | 0x01000000));
            assertFalse(Settings.secureSurface(true));
            assertFalse(MessengerHooks.secureSurface(true));
            assertFalse(MessengerHooks.secureSurface(false));

            assertTrue(Settings.ALLOW_SCREENSHOTS.save(false));
            assertEquals(secure | other, Settings.withoutSecureFlag(secure | other));
            assertEquals(secure | other, MessengerHooks.withoutSecureFlag(secure | other));
            assertTrue(Settings.secureSurface(true));
            assertTrue(MessengerHooks.secureSurface(true));
        } finally {
            Settings.ALLOW_SCREENSHOTS.save(true);
        }
        assertTrue(MessengerHooks.allowScreenshots());
    }

    @Test
    public void clearSecureLayoutParamsStripsSecureFlagOnlyWhileEnabled() {
        int secure = 0x00002000; // WindowManager.LayoutParams.FLAG_SECURE
        int other = 0x00000200;  // WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
        android.view.WindowManager.LayoutParams params = new android.view.WindowManager.LayoutParams();
        try {
            params.flags = secure | other;
            MessengerHooks.clearSecureLayoutParams(params);
            assertEquals(other, params.flags);

            params.flags = secure | other;
            Settings.clearSecureLayoutParams(params);
            assertEquals(other, params.flags);

            assertTrue(Settings.ALLOW_SCREENSHOTS.save(false));
            params.flags = secure | other;
            MessengerHooks.clearSecureLayoutParams(params);
            assertEquals(secure | other, params.flags);
            Settings.clearSecureLayoutParams(params);
            assertEquals(secure | other, params.flags);
        } finally {
            Settings.ALLOW_SCREENSHOTS.save(true);
        }

        // Attributes of an absent window must be ignored instead of throwing.
        MessengerHooks.clearSecureLayoutParams(null);
        Settings.clearSecureLayoutParams(null);
    }

    @Test
    public void markReadButtonReplacesDetailsWhenTopBarIsFull() throws Exception {
        List<Object> buttons = new ArrayList<>();
        buttons.add(new FakeButton("audio_call_button"));
        buttons.add(new FakeButton("video_call_button"));
        buttons.add(new FakeButton(MarkReadButton.DETAILS_TAG));

        FakeButton custom = new FakeButton(MarkReadButton.VIEW_TAG);
        assertTrue(MarkReadButton.place(buttons, custom));
        assertEquals(3, buttons.size());
        assertEquals(custom, buttons.get(2));
    }

    @Test
    public void markReadButtonHoldsAndReplaysSeenOnce() throws Exception {
        Object session = "session-1";
        Object thread = "thread-1";
        FakeHandler handler = new FakeHandler();
        FakeHandler.lastSession = null;
        FakeHandler.lastHandler = null;
        FakeHandler.lastMessageId = null;

        MarkReadButton.held.clear();
        assertTrue(Settings.hideChatSeen(session, thread, handler, "msg-42"));

        assertTrue(MarkReadButton.sendHeld(session, thread));
        assertEquals(session, FakeHandler.lastSession);
        assertEquals(handler, FakeHandler.lastHandler);
        assertEquals("msg-42", FakeHandler.lastMessageId);
        // Second tap has nothing left to replay.
        assertFalse(MarkReadButton.sendHeld(session, thread));
    }
}
