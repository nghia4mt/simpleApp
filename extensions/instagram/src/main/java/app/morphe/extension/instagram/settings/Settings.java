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
}
