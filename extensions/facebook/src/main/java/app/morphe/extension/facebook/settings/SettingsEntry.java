package app.morphe.extension.facebook.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;

import androidx.annotation.Nullable;

import app.morphe.extension.shared.Utils;

/**
 * Minimal entry point for opening simpleApp Facebook settings.
 */
@SuppressWarnings("unused")
public final class SettingsEntry {
    private static final String EXTRA_OPEN_SETTINGS = "app.morphe.extension.facebook.OPEN_SETTINGS";
    private static final String EXTRA_SETTING_KEY = "app.morphe.extension.facebook.SETTING_KEY";

    private SettingsEntry() {
    }

    public static Intent settingIntent(Context context, @Nullable String key) {
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (launch == null) {
            launch = new Intent(Intent.ACTION_MAIN).setPackage(context.getPackageName());
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        launch.putExtra(EXTRA_OPEN_SETTINGS, true);
        if (key != null) launch.putExtra(EXTRA_SETTING_KEY, key);
        return launch;
    }

    public static void onActivityResumed(Activity activity) {
        if (activity == null) return;
        Utils.setActivity(activity);
        Intent intent = activity.getIntent();
        if (intent != null && intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) {
            intent.removeExtra(EXTRA_OPEN_SETTINGS);
            FacebookSettingsUi.show(activity);
        }
    }

    public static void attachLongPress(View view) {
        if (view == null) return;
        view.setOnLongClickListener(v -> {
            Activity activity = Utils.getActivity();
            if (activity != null) {
                FacebookSettingsUi.show(activity);
                return true;
            }
            return false;
        });
    }

    public static void setLogoTouchListener(View view, @Nullable View.OnTouchListener original) {
        if (view != null) {
            if (original != null) view.setOnTouchListener(original);
            attachLongPress(view);
        }
    }

    public static void watchTitleBar(View view) {
        attachLongPress(view);
    }
}
