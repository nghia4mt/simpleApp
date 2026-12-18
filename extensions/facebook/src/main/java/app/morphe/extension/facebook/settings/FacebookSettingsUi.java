package app.morphe.extension.facebook.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.HushfeedPause;

/**
 * Minimal in-app settings dialog for simpleApp Facebook patches.
 */
public final class FacebookSettingsUi {
    private FacebookSettingsUi() {
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        float density = activity.getResources().getDisplayMetrics().density;
        int pad = Math.round(16 * density);

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad / 2, pad, pad / 2);

        List<Runnable> refreshers = new ArrayList<>();

        if (HushfeedPause.isPaused()) {
            LinearLayout banner = new LinearLayout(activity);
            banner.setOrientation(LinearLayout.VERTICAL);
            banner.setPadding(0, 0, 0, Math.round(8 * density));

            TextView notice = new TextView(activity);
            notice.setText("Safe mode paused all features after repeated crashes.");
            notice.setTextSize(13);
            banner.addView(notice);

            Button resumeButton = new Button(activity);
            resumeButton.setText("Resume all features");
            resumeButton.setOnClickListener(v -> {
                HushfeedPause.turnBackOn(activity);
                for (Runnable refresh : refreshers) refresh.run();
                banner.setVisibility(android.view.View.GONE);
            });
            banner.addView(resumeButton);
            container.addView(banner);
        }

        if (SettingsStatus.sponsoredPosts() || SettingsStatus.sponsoredStories()
                || SettingsStatus.sponsoredReels() || SettingsStatus.sponsoredSearch()
                || SettingsStatus.sponsoredProfile() || SettingsStatus.sponsoredMarketplace()) {
            addToggle(
                    activity,
                    container,
                    refreshers,
                    "Remove ads",
                    "Hide sponsored & promoted posts, story ads, reels ads, search ads, and marketplace ads",
                    Settings.HIDE_SPONSORED_POSTS,
                    checked -> {
                        Settings.HIDE_PROMOTED_POSTS.save(checked);
                        Settings.HIDE_SPONSORED_STORIES.save(checked);
                        Settings.HIDE_SPONSORED_REELS.save(checked);
                        Settings.HIDE_SPONSORED_SEARCH_RESULTS.save(checked);
                        Settings.HIDE_SPONSORED_PROFILE_POSTS.save(checked);
                        Settings.HIDE_SPONSORED_MARKETPLACE_LISTINGS.save(checked);
                    }
            );
        }

        if (SettingsStatus.videoDownload()) {
            addToggle(
                    activity,
                    container,
                    refreshers,
                    "Download any video",
                    "Add Download to phone to post, Reels & viewer menus",
                    Settings.DOWNLOAD_VIDEOS,
                    checked -> {
                        Settings.DOWNLOAD_REELS.save(checked);
                        Settings.SHOW_REEL_DOWNLOAD_BUTTON.save(checked);
                    }
            );
        }

        if (SettingsStatus.storyDownload()) {
            addToggle(
                    activity,
                    container,
                    refreshers,
                    "Download any story",
                    "Enable Save on any story (including stories with music)",
                    Settings.DOWNLOAD_STORIES,
                    checked -> Settings.SAVE_STORY_PHOTOS.save(checked)
            );
        }

        if (SettingsStatus.photoDownload()) {
            addToggle(
                    activity,
                    container,
                    refreshers,
                    "Download any photo",
                    "Enable Save photo in viewer, post menus, and comments",
                    Settings.DOWNLOAD_PHOTOS,
                    checked -> {
                        Settings.POST_MENU_PHOTO_SAVE.save(checked);
                        Settings.MARKETPLACE_PHOTO_SAVE.save(checked);
                    }
            );
        }

        if (SettingsStatus.blockTrackers()) {
            addToggle(
                    activity,
                    container,
                    refreshers,
                    "Block trackers",
                    "Hold analytics uploads, camera roll cloud processing, and motion sensors",
                    Settings.HOLD_ANALYTICS_UPLOADS,
                    checked -> {
                        Settings.HOLD_CAMERA_ROLL_PROCESSING.save(checked);
                        Settings.HOLD_MOTION_SENSORS.save(checked);
                    }
            );
        }

        if (SettingsStatus.anonymousStoryViews()) {
            addToggle(
                    activity,
                    container,
                    refreshers,
                    "View stories anonymously",
                    "Stop Facebook telling the server which stories you saw, so you are not in the viewer list",
                    Settings.VIEW_STORIES_ANONYMOUSLY,
                    null
            );
        }

        if (SettingsStatus.storySeenButton()) {
            addToggle(
                    activity,
                    container,
                    refreshers,
                    "Mark as seen button",
                    "Show an eye button on stories to manually mark a story as seen while viewing anonymously",
                    Settings.MARK_STORIES_SEEN,
                    null
            );
        }

        if (SettingsStatus.feedReels()) {
            addToggle(
                    activity,
                    container,
                    refreshers,
                    "Hide Reels in the feed",
                    "Remove Reels carousels and rows from the Home feed",
                    Settings.HIDE_FEED_REELS,
                    null
            );
        }

        if (SettingsStatus.suggestedPosts()) {
            addToggle(
                    activity,
                    container,
                    refreshers,
                    "Hide Suggested for you",
                    "Remove Suggested for you posts and recommendations from the Home feed",
                    Settings.HIDE_SUGGESTED_FOR_YOU,
                    checked -> Settings.HIDE_SUGGESTED_POSTS.save(checked)
            );
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(container);

        new AlertDialog.Builder(activity)
                .setTitle("simpleApp Facebook")
                .setView(scroll)
                .setPositiveButton("Close", null)
                .show();
    }

    private interface OnToggle {
        void onChanged(boolean checked);
    }

    private static void addToggle(
            Context context,
            LinearLayout parent,
            List<Runnable> refreshers,
            String title,
            String summary,
            BooleanSetting setting,
            OnToggle extra
    ) {
        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, Math.round(8 * density), 0, Math.round(8 * density));

        Switch toggle = new Switch(context);
        toggle.setText(title);
        toggle.setTextSize(15);
        toggle.setChecked(setting.get());
        toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked && HushfeedPause.isPaused()) {
                HushfeedPause.turnBackOn(context);
            }
            setting.save(isChecked);
            if (extra != null) extra.onChanged(isChecked);
        });
        refreshers.add(() -> toggle.setChecked(setting.get()));
        row.addView(toggle);

        TextView desc = new TextView(context);
        desc.setText(summary);
        desc.setTextSize(12);
        desc.setAlpha(0.75f);
        desc.setPadding(0, Math.round(2 * density), 0, 0);
        row.addView(desc);

        parent.addView(row);
    }
}
