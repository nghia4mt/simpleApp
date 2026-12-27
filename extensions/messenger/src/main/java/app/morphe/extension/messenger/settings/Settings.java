package app.morphe.extension.messenger.settings;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.util.Locale;

import app.morphe.extension.messenger.MarkReadButton;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.BaseSettings;
import app.morphe.extension.shared.settings.BooleanSetting;

/**
 * Minimal Messenger settings and runtime hook entry points for simpleApp.
 */
@SuppressWarnings("unused")
public final class Settings extends BaseSettings {
    private Settings() {
    }

    // --- 1. Hide ads in chats (enabled by default) ---
    public static final BooleanSetting HIDE_CHAT_ADS =
            new BooleanSetting("messenger_hide_chat_ads", true);

    // --- 2. Hide read receipts & Mark as read button (enabled by default) ---
    public static final BooleanSetting HIDE_READ_RECEIPTS =
            new BooleanSetting("messenger_hide_read_receipts", true);
    public static final BooleanSetting MARK_READ_BUTTON =
            new BooleanSetting("messenger_mark_read_button", true);

    // --- 3. Hide typing indicator (enabled by default) ---
    public static final BooleanSetting HIDE_TYPING_INDICATOR =
            new BooleanSetting("messenger_hide_typing_indicator", true);

    // --- 4. Allow screenshots (enabled by default) ---
    public static final BooleanSetting ALLOW_SCREENSHOTS =
            new BooleanSetting("messenger_allow_screenshots", true);

    // --- 5. Appear offline (enabled by default) ---
    public static final BooleanSetting APPEAR_OFFLINE =
            new BooleanSetting("messenger_appear_offline", true);

    // --- 6. Hide People You May Know suggestions (enabled by default) ---
    public static final BooleanSetting HIDE_PEOPLE_YOU_MAY_KNOW =
            new BooleanSetting("messenger_hide_people_you_may_know", true);

    // --- 7. Hide Meta AI button (enabled by default) ---
    public static final BooleanSetting HIDE_META_AI_BUTTON =
            new BooleanSetting("messenger_hide_meta_ai_button", true);

    // --- 8. View stories anonymously (enabled by default) ---
    public static final BooleanSetting VIEW_STORIES_ANONYMOUSLY =
            new BooleanSetting("messenger_view_stories_anonymously", true);

    /** Replacement handed back while a People You May Know identifier is filtered out. */
    public static final String HIDDEN_PYMK_IDENTIFIER = "__morphe_hidden_people_you_may_know__";

    /** Lowercase markers that identify a People You May Know unit or section. */
    private static final String[] PYMK_IDENTIFIER_MARKERS = {
            "people_you_may_know",
            "peopleyoumayknow",
            "people you may know",
            "pymk",
            "contact_suggestion",
            "contact_suggestions",
            "friend_suggestion",
            "friend_suggestions",
            "suggested_people",
            "you_may_know",
    };

    /**
     * Safely initializes the shared extension context during Messenger startup.
     * Early startup or secondary processes can throw before {@code super.onCreate()}
     * finishes attaching the application context.
     */
    public static void initContext(@Nullable Context context) {
        if (context == null) {
            return;
        }
        try {
            Utils.setContext(context);
        } catch (Throwable failure) {
            Logger.printException(() -> "Settings: failed to initialize Messenger context", failure);
        }
    }

    /** Returns true when ad banners and promotions in chats should be hidden. */
    public static boolean hideChatAds() {
        return HIDE_CHAT_ADS.get();
    }

    /** Returns true when ad impression and click-to-message entry events should be skipped. */
    public static boolean stopAdEvents() {
        return HIDE_CHAT_ADS.get();
    }

    /**
     * Suppresses outgoing "Seen" broadcast when opening a chat, while holding the
     * latest read job so the chat top bar's Mark as read button can send it on demand.
     */
    public static boolean hideChatSeen(
            @Nullable Object session,
            @Nullable Object thread,
            @Nullable Object handler,
            @Nullable String messageId
    ) {
        if (MarkReadButton.replaying()) {
            return false;
        }
        if (!HIDE_READ_RECEIPTS.get()) {
            return false;
        }
        MarkReadButton.hold(session, thread, handler, messageId);
        return true;
    }

    /** Returns true when outgoing standard typing indicators should be suppressed. */
    public static boolean hideTyping() {
        return HIDE_TYPING_INDICATOR.get();
    }

    /** Clears the outgoing encrypted typing flag while Hide typing indicator is enabled. */
    public static boolean outgoingTyping(boolean typing) {
        return !HIDE_TYPING_INDICATOR.get() && typing;
    }

    /** Returns true when FLAG_SECURE screenshot protection should be removed. */
    public static boolean allowScreenshots() {
        return ALLOW_SCREENSHOTS.get();
    }

    /**
     * Removes {@code WindowManager.LayoutParams.FLAG_SECURE} from a Window flags or mask
     * argument so screenshots and screen recording are allowed.
     */
    public static int withoutSecureFlag(int value) {
        return allowScreenshots() ? value & ~WindowManager.LayoutParams.FLAG_SECURE : value;
    }

    /** Clears FLAG_SECURE from Window attributes right before they are applied to the window. */
    public static void clearSecureLayoutParams(@Nullable WindowManager.LayoutParams params) {
        if (params == null || !allowScreenshots()) {
            return;
        }
        params.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
    }

    /** Returns the flag to pass to SurfaceView.setSecure, disabling it while screenshots are allowed. */
    public static boolean secureSurface(boolean secure) {
        return !allowScreenshots() && secure;
    }

    /** Returns true when active-status / presence reporting should be suppressed. */
    public static boolean appearOffline() {
        return APPEAR_OFFLINE.get();
    }

    /** Returns the online flag Messenger is allowed to report while Appear offline is on. */
    public static boolean shouldReportOnline(boolean online) {
        return online && !appearOffline();
    }

    /** Returns true when an active-status (presence) update should still be sent. */
    public static boolean isPresenceActive(boolean active) {
        return !appearOffline() && active;
    }

    /**
     * Rewrites Messenger's outgoing {@code PresenceStatus} enum on the Distribution Gateway
     * presence stream while Appear offline is enabled: {@code ACTIVE} is downgraded to
     * {@code IDLE}, matching what Messenger reports when backgrounded.
     */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object presenceToOthers(@Nullable Object status) {
        if (!(status instanceof Enum) || !"ACTIVE".equals(((Enum<?>) status).name())) {
            return status;
        }
        if (!appearOffline()) {
            return status;
        }
        try {
            return Enum.valueOf((Class) ((Enum<?>) status).getDeclaringClass(), "IDLE");
        } catch (IllegalArgumentException failure) {
            Logger.printException(() -> "Settings: PresenceStatus enum has no IDLE constant", failure);
            return status;
        }
    }

    /**
     * Drops presence related topics (active status, {@code /t_p}, orca presence) by returning
     * {@code null} while Appear offline is enabled, so nothing is published to other users.
     */
    @Nullable
    public static String filterPresenceTopic(@Nullable String topic) {
        if (topic == null || !appearOffline()) {
            return topic;
        }
        return isPresenceTopic(topic) ? null : topic;
    }

    /** Returns true when the given MQTT/publish topic carries presence or active-status data. */
    private static boolean isPresenceTopic(String topic) {
        String value = topic.toLowerCase(Locale.ROOT);
        return value.contains("/t_p")
                || value.contains("orca_presence")
                || value.contains("presence")
                || value.contains("active_status")
                || value.contains("activestatus");
    }

    /** Returns true when People You May Know suggestion units should be hidden. */
    public static boolean hidePeopleYouMayKnow() {
        return HIDE_PEOPLE_YOU_MAY_KNOW.get();
    }

    /** Returns true when the Meta AI button beside the Chats search box should be hidden. */
    public static boolean hideMetaAiButton() {
        return HIDE_META_AI_BUTTON.get();
    }

    /**
     * Returns true when story views must stay anonymous, skipping the outgoing
     * "story seen" report that Messenger sends while a story is opened.
     */
    public static boolean viewStoriesAnonymously() {
        return VIEW_STORIES_ANONYMOUSLY.get();
    }

    /**
     * Returns true when the given unit type, section key, or identifier belongs to the
     * People You May Know (friend suggestion) family of suggestions.
     */
    public static boolean isPeopleYouMayKnowIdentifier(@Nullable String identifier) {
        if (identifier == null || identifier.isEmpty()) {
            return false;
        }
        String value = identifier.toLowerCase(Locale.ROOT);
        for (String marker : PYMK_IDENTIFIER_MARKERS) {
            if (value.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    /** Returns true when the given identifier must be dropped while the setting is enabled. */
    public static boolean shouldHidePeopleYouMayKnow(@Nullable String identifier) {
        return hidePeopleYouMayKnow() && isPeopleYouMayKnowIdentifier(identifier);
    }

    /**
     * Drops a suggestion unit while Hide People You May Know is enabled, returning
     * {@code null} so the caller skips rendering the section.
     */
    @Nullable
    public static Object filterSuggestionUnit(@Nullable Object unit, @Nullable String identifier) {
        if (unit == null || !shouldHidePeopleYouMayKnow(identifier)) {
            return unit;
        }
        return null;
    }

    /** Returns true when the given suggestion unit must not be rendered. */
    public static boolean shouldBlockPymkView(@Nullable Object unit, @Nullable String identifier) {
        return unit != null && shouldHidePeopleYouMayKnow(identifier);
    }

    /**
     * Swaps a People You May Know identifier constant for an inert sentinel while the
     * setting is enabled, so the suggestion never resolves to a renderable unit.
     */
    @Nullable
    public static String filterPymkIdentifier(@Nullable String identifier) {
        if (identifier == null || !hidePeopleYouMayKnow()) {
            return identifier;
        }
        return isPeopleYouMayKnowIdentifier(identifier) ? HIDDEN_PYMK_IDENTIFIER : identifier;
    }

    /** Opens the in-app settings dialog when long-pressing the Messenger logo in Chats. */
    public static void logoLongPressed(@Nullable Context context) {
        Activity activity = resolveActivity(context);
        if (activity == null) {
            return;
        }
        try {
            MessengerSettingsUi.show(activity);
        } catch (Throwable failure) {
            Logger.printException(() -> "Settings: failed to open Messenger settings", failure);
            try {
                Toast.makeText(
                        activity,
                        "simpleApp error: " + failure.getClass().getSimpleName() + ": " + failure.getMessage(),
                        Toast.LENGTH_LONG
                ).show();
            } catch (Throwable ignored) {
            }
        }
    }

    @Nullable
    private static Activity resolveActivity(@Nullable Context context) {
        Context ctx = context;
        for (int i = 0; i < 10 && ctx instanceof ContextWrapper; i++) {
            if (ctx instanceof Activity) {
                Activity found = (Activity) ctx;
                if (!found.isFinishing() && !found.isDestroyed()) {
                    return found;
                }
            }
            ctx = ((ContextWrapper) ctx).getBaseContext();
        }
        Activity current = Utils.getActivity();
        if (current != null && !current.isFinishing() && !current.isDestroyed()) {
            return current;
        }
        return null;
    }
}
