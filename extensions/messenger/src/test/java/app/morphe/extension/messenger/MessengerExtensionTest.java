package app.morphe.extension.messenger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
    }

    @Test
    public void defaultSettingsEnableAllRequestedFeatures() {
        assertTrue(Settings.HIDE_CHAT_ADS.defaultValue);
        assertTrue(Settings.HIDE_READ_RECEIPTS.defaultValue);
        assertTrue(Settings.MARK_READ_BUTTON.defaultValue);
        assertTrue(Settings.HIDE_TYPING_INDICATOR.defaultValue);
        assertTrue(Settings.hideChatAds());
        assertTrue(Settings.hideTyping());
        assertFalse(Settings.outgoingTyping(true));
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
