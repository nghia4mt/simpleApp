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
}
