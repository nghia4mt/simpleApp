package app.morphe.extension.messenger;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.annotation.Nullable;

import app.morphe.extension.messenger.settings.MessengerSettingsUi;
import app.morphe.extension.messenger.settings.Settings;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Lightweight, BaseSettings-free entry points for all Messenger bytecode hooks.
 * <p>
 * Intentionally does NOT extend {@code BaseSettings} and holds NO {@code Setting} static fields.
 * Calling {@link #initContext(Context)} or any hook before {@code Utils.setContext(Context)}
 * completes will never trigger {@code BaseSettings.<clinit>()} prematurely (which otherwise throws
 * {@code ExceptionInInitializerError} / {@code NullPointerException} in {@code SharedPrefCategory}).
 */
@SuppressWarnings("unused")
public final class MessengerHooks {
    private MessengerHooks() {
    }

    /**
     * Initializes the shared extension context during Messenger startup.
     * Safe to invoke before {@code BaseSettings} is loaded and in secondary processes.
     */
    public static void initContext(@Nullable Context context) {
        if (context == null) {
            return;
        }
        try {
            Utils.setContext(context);
        } catch (Throwable failure) {
            Logger.printException(() -> "MessengerHooks: failed to initialize Messenger context", failure);
        }
    }

    /** Returns true when ad banners and promotions in chats should be hidden. */
    public static boolean hideChatAds() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_CHAT_ADS.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /** Returns true when ad impression and click-to-message entry events should be skipped. */
    public static boolean stopAdEvents() {
        return hideChatAds();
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
        boolean enabled = true;
        if (Utils.isContextSet()) {
            try {
                enabled = Settings.HIDE_READ_RECEIPTS.get();
            } catch (Throwable ignored) {
                enabled = true;
            }
        }
        if (!enabled) {
            return false;
        }
        try {
            MarkReadButton.hold(session, thread, handler, messageId);
        } catch (Throwable ignored) {
        }
        return true;
    }

    /**
     * Returns true when the outgoing "Seen" broadcast must be skipped, so the read job still runs
     * and clears local unread state when a chat is opened, but no read receipt leaves the device.
     * Returns false while the Mark as read button replays the held Seen, so it goes out once.
     */
    public static boolean skipSeenBroadcast() {
        if (MarkReadButton.replaying()) {
            return false;
        }
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_READ_RECEIPTS.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /** Returns true when outgoing standard typing indicators should be suppressed. */
    public static boolean hideTyping() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_TYPING_INDICATOR.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /** Clears the outgoing encrypted typing flag while Hide typing indicator is enabled. */
    public static boolean outgoingTyping(boolean typing) {
        return !hideTyping() && typing;
    }

    /** Returns true when FLAG_SECURE screenshot protection should be removed. */
    public static boolean allowScreenshots() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.ALLOW_SCREENSHOTS.get();
        } catch (Throwable failure) {
            return true;
        }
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
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.APPEAR_OFFLINE.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /** Returns the online flag Messenger is allowed to report while Appear offline is on. */
    public static boolean shouldReportOnline(boolean online) {
        return online && !appearOffline();
    }

    /** Returns true when an active-status (presence) update should be dropped. */
    public static boolean suppressActiveStatus(boolean active) {
        return appearOffline() && active;
    }

    /** Alias of {@link #shouldReportOnline(boolean)} for active-status flags. */
    public static boolean isPresenceActive(boolean active) {
        return shouldReportOnline(active);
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
            Logger.printException(() -> "MessengerHooks: PresenceStatus enum has no IDLE constant", failure);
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
        try {
            return Settings.filterPresenceTopic(topic);
        } catch (Throwable failure) {
            return null;
        }
    }

    /** Returns true when People You May Know suggestion units should be hidden. */
    public static boolean hidePeopleYouMayKnow() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_PEOPLE_YOU_MAY_KNOW.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /** Returns true when the Meta AI button beside the Chats search box should be hidden. */
    public static boolean hideMetaAiButton() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_META_AI_BUTTON.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /**
     * Returns true when story views must stay anonymous. Running the story mark-read
     * handler while this returns true is skipped so no seen report leaves the device.
     */
    public static boolean viewStoriesAnonymously() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.VIEW_STORIES_ANONYMOUSLY.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /**
     * Returns true when the given unit type, section key, or identifier belongs to the
     * People You May Know family and must be dropped while the setting is enabled.
     */
    public static boolean shouldHidePeopleYouMayKnow(@Nullable String identifier) {
        if (!hidePeopleYouMayKnow()) {
            return false;
        }
        try {
            return Settings.isPeopleYouMayKnowIdentifier(identifier);
        } catch (Throwable failure) {
            return false;
        }
    }

    /**
     * Drops a People You May Know suggestion unit by returning {@code null} while the
     * setting is enabled, so the caller skips rendering the section.
     */
    @Nullable
    public static Object filterSuggestionUnit(@Nullable Object unit, @Nullable String identifier) {
        if (unit == null || !hidePeopleYouMayKnow()) {
            return unit;
        }
        try {
            return Settings.filterSuggestionUnit(unit, identifier);
        } catch (Throwable failure) {
            return unit;
        }
    }

    /** Returns true when the given suggestion unit must not be rendered. */
    public static boolean shouldBlockPymkView(@Nullable Object unit, @Nullable String identifier) {
        if (unit == null || !hidePeopleYouMayKnow()) {
            return false;
        }
        try {
            return Settings.shouldBlockPymkView(unit, identifier);
        } catch (Throwable failure) {
            return false;
        }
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
        try {
            return Settings.filterPymkIdentifier(identifier);
        } catch (Throwable failure) {
            return identifier;
        }
    }

    /** Opens the in-app settings dialog when long-pressing the Messenger logo in Chats. */
    public static void logoLongPressed(@Nullable Context context) {
        if (!Utils.isContextSet() && context != null) {
            initContext(context.getApplicationContext() != null ? context.getApplicationContext() : context);
        }
        Activity activity = resolveActivity(context);
        if (activity == null) {
            return;
        }
        try {
            MessengerSettingsUi.show(activity);
        } catch (Throwable failure) {
            Logger.printException(() -> "MessengerHooks: failed to open Messenger settings", failure);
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
