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
        static Boolean skipDuringReplay;

        static void broadcast(Object session, FakeHandler handler, String messageId) {
            lastSession = session;
            lastHandler = handler;
            lastMessageId = messageId;
            skipDuringReplay = MessengerHooks.skipSeenBroadcast();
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
        assertFalse(SettingsStatus.hidePeopleYouMayKnow());
        assertFalse(SettingsStatus.hideMetaAiButton());
        assertFalse(SettingsStatus.viewStoriesAnonymously());
    }

    @Test
    public void defaultSettingsEnableAllRequestedFeatures() {
        assertTrue(Settings.HIDE_CHAT_ADS.defaultValue);
        assertTrue(Settings.HIDE_READ_RECEIPTS.defaultValue);
        assertTrue(Settings.MARK_READ_BUTTON.defaultValue);
        assertTrue(Settings.HIDE_TYPING_INDICATOR.defaultValue);
        assertTrue(Settings.ALLOW_SCREENSHOTS.defaultValue);
        assertTrue(Settings.APPEAR_OFFLINE.defaultValue);
        assertTrue(Settings.HIDE_PEOPLE_YOU_MAY_KNOW.defaultValue);
        assertTrue(Settings.HIDE_META_AI_BUTTON.defaultValue);
        assertTrue(Settings.VIEW_STORIES_ANONYMOUSLY.defaultValue);
        assertTrue(Settings.hideChatAds());
        assertTrue(Settings.hideTyping());
        assertFalse(Settings.outgoingTyping(true));
    }

    @Test
    public void hidePeopleYouMayKnowFiltersSuggestionsAndCanBeToggledOff() {
        String unit = "suggestion-unit";
        try {
            assertTrue(Settings.HIDE_PEOPLE_YOU_MAY_KNOW.get());
            assertTrue(Settings.hidePeopleYouMayKnow());
            assertTrue(MessengerHooks.hidePeopleYouMayKnow());

            // Known People You May Know identifiers are recognised, others are left alone.
            assertTrue(Settings.isPeopleYouMayKnowIdentifier("people_you_may_know"));
            assertTrue(Settings.isPeopleYouMayKnowIdentifier("PaginatedPeopleYouMayKnowFeedUnit"));
            assertTrue(Settings.isPeopleYouMayKnowIdentifier("pymk_section"));
            assertTrue(Settings.isPeopleYouMayKnowIdentifier("CONTACT_SUGGESTION"));
            assertTrue(MessengerHooks.shouldHidePeopleYouMayKnow("friend_suggestions"));
            assertTrue(Settings.shouldHidePeopleYouMayKnow("friend_suggestions"));
            assertFalse(Settings.isPeopleYouMayKnowIdentifier("messaging_thread"));
            assertFalse(Settings.isPeopleYouMayKnowIdentifier(null));
            assertFalse(Settings.isPeopleYouMayKnowIdentifier(""));
            assertFalse(MessengerHooks.shouldHidePeopleYouMayKnow("messaging_thread"));

            // Suggestion units are dropped only for PYMK identifiers.
            assertNull(Settings.filterSuggestionUnit(unit, "people_you_may_know"));
            assertNull(MessengerHooks.filterSuggestionUnit(unit, "pymk_section"));
            assertEquals(unit, Settings.filterSuggestionUnit(unit, "stories_unit"));
            assertEquals(unit, MessengerHooks.filterSuggestionUnit(unit, "stories_unit"));
            assertNull(Settings.filterSuggestionUnit(null, "people_you_may_know"));
            assertTrue(Settings.shouldBlockPymkView(unit, "pymk_section"));
            assertTrue(MessengerHooks.shouldBlockPymkView(unit, "pymk_section"));
            assertFalse(MessengerHooks.shouldBlockPymkView(unit, "stories_unit"));
            assertFalse(MessengerHooks.shouldBlockPymkView(null, "pymk_section"));

            // Identifier constants become inert while hiding.
            assertEquals(Settings.HIDDEN_PYMK_IDENTIFIER, Settings.filterPymkIdentifier("pymk"));
            assertEquals(Settings.HIDDEN_PYMK_IDENTIFIER, MessengerHooks.filterPymkIdentifier("pymk"));
            assertEquals("inbox", MessengerHooks.filterPymkIdentifier("inbox"));
            assertNull(MessengerHooks.filterPymkIdentifier(null));

            // Turning the setting off restores stock behaviour.
            assertTrue(Settings.HIDE_PEOPLE_YOU_MAY_KNOW.save(false));
            assertFalse(Settings.hidePeopleYouMayKnow());
            assertFalse(MessengerHooks.hidePeopleYouMayKnow());
            assertFalse(MessengerHooks.shouldHidePeopleYouMayKnow("people_you_may_know"));
            assertEquals(unit, Settings.filterSuggestionUnit(unit, "people_you_may_know"));
            assertEquals(unit, MessengerHooks.filterSuggestionUnit(unit, "people_you_may_know"));
            assertFalse(MessengerHooks.shouldBlockPymkView(unit, "people_you_may_know"));
            assertEquals("pymk", Settings.filterPymkIdentifier("pymk"));
            assertEquals("pymk", MessengerHooks.filterPymkIdentifier("pymk"));
        } finally {
            Settings.HIDE_PEOPLE_YOU_MAY_KNOW.save(true);
        }
        assertTrue(MessengerHooks.hidePeopleYouMayKnow());
        assertNull(MessengerHooks.filterSuggestionUnit(unit, "people_you_may_know"));
        assertEquals(Settings.HIDDEN_PYMK_IDENTIFIER, MessengerHooks.filterPymkIdentifier("pymk"));
    }

    @Test
    public void hideMetaAiButtonIsEnabledByDefaultAndCanBeToggledOff() {
        try {
            assertTrue(Settings.HIDE_META_AI_BUTTON.get());
            assertTrue(Settings.hideMetaAiButton());
            assertTrue(MessengerHooks.hideMetaAiButton());

            // Turning the setting off restores the stock Meta AI button.
            assertTrue(Settings.HIDE_META_AI_BUTTON.save(false));
            assertFalse(Settings.hideMetaAiButton());
            assertFalse(MessengerHooks.hideMetaAiButton());
        } finally {
            Settings.HIDE_META_AI_BUTTON.save(true);
        }
        assertTrue(Settings.hideMetaAiButton());
        assertTrue(MessengerHooks.hideMetaAiButton());
    }

    @Test
    public void viewStoriesAnonymouslyIsEnabledByDefaultAndCanBeToggledOff() {
        try {
            assertTrue(Settings.VIEW_STORIES_ANONYMOUSLY.get());
            assertTrue(Settings.viewStoriesAnonymously());
            assertTrue(MessengerHooks.viewStoriesAnonymously());

            // Turning the setting off lets Messenger report story views again.
            assertTrue(Settings.VIEW_STORIES_ANONYMOUSLY.save(false));
            assertFalse(Settings.viewStoriesAnonymously());
            assertFalse(MessengerHooks.viewStoriesAnonymously());
        } finally {
            Settings.VIEW_STORIES_ANONYMOUSLY.save(true);
        }
        assertTrue(Settings.viewStoriesAnonymously());
        assertTrue(MessengerHooks.viewStoriesAnonymously());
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

    @Test
    public void skipSeenBroadcastOnlyDropsTheBroadcastAndLetsReplayThrough() throws Exception {
        Object session = "session-2";
        Object thread = "thread-2";
        FakeHandler handler = new FakeHandler();
        FakeHandler.skipDuringReplay = null;
        MarkReadButton.held.clear();

        try {
            assertTrue(Settings.HIDE_READ_RECEIPTS.get());
            assertTrue(MessengerHooks.skipSeenBroadcast());

            // Recording the Seen must not throw; the read job still runs locally.
            assertTrue(MessengerHooks.hideChatSeen(session, thread, handler, "msg-7"));

            // The Mark as read button replay sends the broadcast once.
            assertTrue(MarkReadButton.sendHeld(session, thread));
            assertEquals(Boolean.FALSE, FakeHandler.skipDuringReplay);
            assertEquals("msg-7", FakeHandler.lastMessageId);

            // Outside a replay the broadcast is skipped again.
            assertTrue(MessengerHooks.skipSeenBroadcast());

            // Turning the setting off restores stock behaviour.
            assertTrue(Settings.HIDE_READ_RECEIPTS.save(false));
            assertFalse(MessengerHooks.skipSeenBroadcast());
            assertFalse(MessengerHooks.hideChatSeen(session, thread, handler, "msg-8"));
            assertFalse(MarkReadButton.sendHeld(session, thread));
        } finally {
            Settings.HIDE_READ_RECEIPTS.save(true);
        }
        assertTrue(MessengerHooks.skipSeenBroadcast());
    }

    enum FakePresenceStatus {
        OFFLINE, ACTIVE, IDLE, DISABLED
    }

    enum FakeLopsidedPresenceStatus {
        ACTIVE, OFFLINE
    }

    @Test
    public void presenceToOthersDowngradesActiveToIdleOnlyWhileEnabled() {
        try {
            assertTrue(Settings.APPEAR_OFFLINE.get());
            assertEquals(FakePresenceStatus.IDLE, MessengerHooks.presenceToOthers(FakePresenceStatus.ACTIVE));
            assertEquals(FakePresenceStatus.IDLE, Settings.presenceToOthers(FakePresenceStatus.ACTIVE));
            assertEquals(FakePresenceStatus.IDLE, MessengerHooks.presenceToOthers(FakePresenceStatus.IDLE));
            assertEquals(FakePresenceStatus.OFFLINE, MessengerHooks.presenceToOthers(FakePresenceStatus.OFFLINE));
            assertEquals(FakePresenceStatus.DISABLED, MessengerHooks.presenceToOthers(FakePresenceStatus.DISABLED));
            assertNull(MessengerHooks.presenceToOthers(null));
            assertEquals("not-an-enum", MessengerHooks.presenceToOthers("not-an-enum"));
            // Enum missing IDLE falls back to original value without throwing.
            assertEquals(
                    FakeLopsidedPresenceStatus.ACTIVE,
                    MessengerHooks.presenceToOthers(FakeLopsidedPresenceStatus.ACTIVE)
            );

            assertTrue(Settings.APPEAR_OFFLINE.save(false));
            assertEquals(FakePresenceStatus.ACTIVE, MessengerHooks.presenceToOthers(FakePresenceStatus.ACTIVE));
            assertEquals(FakePresenceStatus.ACTIVE, Settings.presenceToOthers(FakePresenceStatus.ACTIVE));
        } finally {
            Settings.APPEAR_OFFLINE.save(true);
        }
        assertEquals(FakePresenceStatus.IDLE, MessengerHooks.presenceToOthers(FakePresenceStatus.ACTIVE));
    }

    @Test
    public void markReadButtonUsesEnglishLabel() {
        assertEquals("Mark as read", MarkReadButton.label());
    }
}
