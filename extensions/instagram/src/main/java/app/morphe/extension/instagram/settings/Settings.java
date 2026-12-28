package app.morphe.extension.instagram.settings;

import app.morphe.extension.shared.settings.BaseSettings;
import app.morphe.extension.shared.settings.BooleanSetting;

/**
 * Minimal Instagram settings for simpleApp.
 */
@SuppressWarnings("unused")
public final class Settings extends BaseSettings {
    private Settings() {
    }

    public static final BooleanSetting ALLOW_SCREENSHOTS =
            new BooleanSetting("instagram_allow_screenshots", true);

    public static final BooleanSetting HIDE_HOME_FEED =
            new BooleanSetting("instagram_hide_home_feed", true);

    public static final BooleanSetting DOWNLOAD_REEL =
            new BooleanSetting("instagram_download_reel", true);

    public static final BooleanSetting DOWNLOAD_STORY =
            new BooleanSetting("instagram_download_story", true);

    public static final BooleanSetting DOWNLOAD_VIDEO =
            new BooleanSetting("instagram_download_video", true);

    public static final BooleanSetting DOWNLOAD_VOICE_MESSAGES =
            new BooleanSetting("instagram_download_voice_messages", true);

    public static final BooleanSetting REELS_HIDE_FOLLOW_BUTTON =
            new BooleanSetting("instagram_reels_hide_follow_button", true);

    public static final BooleanSetting REELS_HIDE_PROMO_PILLS =
            new BooleanSetting("instagram_reels_hide_promo_pills", true);

    public static final BooleanSetting REELS_HIDE_CAMERA_BUTTON =
            new BooleanSetting("instagram_reels_hide_camera_button", true);

    public static final BooleanSetting REELS_HIDE_SOCIAL_OVERLAYS =
            new BooleanSetting("instagram_reels_hide_social_overlays", true);

    public static final BooleanSetting HIDE_REELS_TAB =
            new BooleanSetting("instagram_hide_reels_tab", true);

    public static final BooleanSetting HIDE_SUGGESTED_ACCOUNTS =
            new BooleanSetting("instagram_hide_suggested_accounts", true);

    public static final BooleanSetting HIDE_STRANGER_STORIES =
            new BooleanSetting("instagram_hide_stranger_stories", true);
}
