package app.morphe.extension.instagram.settings;

/**
 * Compile-time patch status flags. Each method starts as {@code false} and is rewritten
 * to {@code return true} by its corresponding Morphe patch when applied.
 */
@SuppressWarnings("unused")
public final class SettingsStatus {
    private SettingsStatus() {
    }

    public static boolean allowScreenshots() {
        return false;
    }

    public static boolean hideHomeFeed() {
        return false;
    }

    public static boolean downloadReel() {
        return false;
    }

    public static boolean downloadStory() {
        return false;
    }

    public static boolean downloadVideo() {
        return false;
    }

    public static boolean downloadVoiceMessages() {
        return false;
    }

    public static boolean cleanUpReels() {
        return false;
    }

    public static boolean hideReelsTab() {
        return false;
    }

    public static boolean hideSuggestedAccounts() {
        return false;
    }

    public static boolean hideStrangerStories() {
        return false;
    }
}
