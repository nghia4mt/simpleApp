package app.morphe.extension.messenger.settings;

/**
 * Compile-time patch status flags. Each method starts as {@code false} and is rewritten
 * to {@code return true} by its corresponding Morphe patch when applied.
 */
@SuppressWarnings("unused")
public final class SettingsStatus {
    private SettingsStatus() {
    }

    public static boolean hideChatAds() {
        return false;
    }

    public static boolean hideReadReceipts() {
        return false;
    }

    public static boolean markReadButton() {
        return false;
    }

    public static boolean hideTypingIndicator() {
        return false;
    }

    public static boolean allowScreenshots() {
        return false;
    }

    public static boolean appearOffline() {
        return false;
    }

    public static boolean hidePeopleYouMayKnow() {
        return false;
    }

    public static boolean hideMetaAiButton() {
        return false;
    }

    public static boolean viewStoriesAnonymously() {
        return false;
    }
}
