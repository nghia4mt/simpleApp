package app.morphe.extension.facebook.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.HushfeedPause;

/**
 * In-app settings dialog for simpleApp Facebook patches, opened by
 * long-pressing the Facebook logo. Programmatic UI (no resources to merge):
 * grouped cards for Feed & ads / Downloads / Privacy, each row is a big
 * touch target with an icon, title, one-line summary and a switch.
 */
public final class FacebookSettingsUi {
    private static final int ACCENT = Color.rgb(0x18, 0x77, 0xF2); // Facebook blue

    private FacebookSettingsUi() {
    }

    /** Light/dark palette derived from the system night mode. */
    private static final class Palette {
        final int pageBg, cardBg, divider, textPrimary, textSecondary, iconBg;

        Palette(boolean dark) {
            pageBg = dark ? Color.rgb(0x18, 0x19, 0x1A) : Color.rgb(0xF0, 0xF2, 0xF5);
            cardBg = dark ? Color.rgb(0x24, 0x25, 0x26) : Color.WHITE;
            divider = dark ? Color.rgb(0x3A, 0x3B, 0x3C) : Color.rgb(0xE4, 0xE6, 0xEB);
            textPrimary = dark ? Color.rgb(0xE4, 0xE6, 0xEB) : Color.rgb(0x1C, 0x1E, 0x21);
            textSecondary = dark ? Color.rgb(0xB0, 0xB3, 0xB8) : Color.rgb(0x65, 0x67, 0x6B);
            iconBg = dark ? Color.rgb(0x2D, 0x3B, 0x52) : Color.rgb(0xE7, 0xF0, 0xFD);
        }
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        try {
            showInternal(activity);
        } catch (Throwable failure) {
            Logger.printException(() -> "FacebookSettingsUi: failed to show dialog", failure);
            try {
                Toast.makeText(
                        activity,
                        "simpleApp settings error: " + failure.getClass().getSimpleName() + ": " + failure.getMessage(),
                        Toast.LENGTH_LONG
                ).show();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void showInternal(Activity activity) {
        float density = activity.getResources().getDisplayMetrics().density;
        boolean dark = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        Palette p = new Palette(dark);
        int pad = Math.round(16 * density);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(p.pageBg);

        root.addView(header(activity, p, density, pad));

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad / 2, pad, pad);

        List<Runnable> refreshers = new ArrayList<>();

        boolean paused = false;
        try {
            paused = HushfeedPause.isPaused();
        } catch (Throwable ignored) {
        }
        if (paused) {
            container.addView(safeModeBanner(activity, p, density, refreshers));
        }

        // --- Feed & ads ---
        boolean anyFeed = SettingsStatus.sponsoredPosts() || SettingsStatus.sponsoredStories()
                || SettingsStatus.sponsoredReels() || SettingsStatus.sponsoredSearch()
                || SettingsStatus.sponsoredProfile() || SettingsStatus.sponsoredMarketplace()
                || SettingsStatus.feedReels() || SettingsStatus.suggestedPosts();
        if (anyFeed) {
            LinearLayout card = section(activity, p, container, "Feed & ads", density, pad);
            if (SettingsStatus.sponsoredPosts() || SettingsStatus.sponsoredStories()
                    || SettingsStatus.sponsoredReels() || SettingsStatus.sponsoredSearch()
                    || SettingsStatus.sponsoredProfile() || SettingsStatus.sponsoredMarketplace()) {
                addToggle(activity, p, card, refreshers, "🛑", "Remove ads",
                        "Hide sponsored & promoted content everywhere",
                        Settings.HIDE_SPONSORED_POSTS,
                        checked -> {
                            Settings.HIDE_PROMOTED_POSTS.save(checked);
                            Settings.HIDE_SPONSORED_STORIES.save(checked);
                            Settings.HIDE_SPONSORED_REELS.save(checked);
                            Settings.HIDE_SPONSORED_SEARCH_RESULTS.save(checked);
                            Settings.HIDE_SPONSORED_PROFILE_POSTS.save(checked);
                            Settings.HIDE_SPONSORED_MARKETPLACE_LISTINGS.save(checked);
                        });
            }
            if (SettingsStatus.feedReels()) {
                addToggle(activity, p, card, refreshers, "🎬", "Hide Reels in the feed",
                        "Remove Reels rows from your Home feed",
                        Settings.HIDE_FEED_REELS, null);
            }
            if (SettingsStatus.suggestedPosts()) {
                addToggle(activity, p, card, refreshers, "✨", "Hide Suggested for you",
                        "Remove “Suggested for you” posts from your Home feed",
                        Settings.HIDE_SUGGESTED_FOR_YOU,
                        checked -> Settings.HIDE_SUGGESTED_POSTS.save(checked));
            }
        }

        // --- Downloads ---
        if (SettingsStatus.videoDownload() || SettingsStatus.storyDownload()
                || SettingsStatus.photoDownload()) {
            LinearLayout card = section(activity, p, container, "Downloads", density, pad);
            if (SettingsStatus.videoDownload()) {
                addToggle(activity, p, card, refreshers, "⬇️", "Download any video",
                        "Save videos & Reels to your phone",
                        Settings.DOWNLOAD_VIDEOS,
                        checked -> {
                            Settings.DOWNLOAD_REELS.save(checked);
                            Settings.SHOW_REEL_DOWNLOAD_BUTTON.save(checked);
                        });
            }
            if (SettingsStatus.storyDownload()) {
                addToggle(activity, p, card, refreshers, "📖", "Download any story",
                        "Save any story, even stories with music",
                        Settings.DOWNLOAD_STORIES,
                        checked -> Settings.SAVE_STORY_PHOTOS.save(checked));
            }
            if (SettingsStatus.photoDownload()) {
                addToggle(activity, p, card, refreshers, "🖼️", "Download any photo",
                        "Save photos from posts, viewer & comments",
                        Settings.DOWNLOAD_PHOTOS,
                        checked -> {
                            Settings.POST_MENU_PHOTO_SAVE.save(checked);
                            Settings.MARKETPLACE_PHOTO_SAVE.save(checked);
                        });
            }
        }

        // --- Privacy ---
        if (SettingsStatus.blockTrackers() || SettingsStatus.anonymousStoryViews()
                || SettingsStatus.storySeenButton()) {
            LinearLayout card = section(activity, p, container, "Privacy", density, pad);
            if (SettingsStatus.blockTrackers()) {
                addToggle(activity, p, card, refreshers, "🛡️", "Block trackers",
                        "Stop analytics, camera-roll & motion-sensor tracking",
                        Settings.HOLD_ANALYTICS_UPLOADS,
                        checked -> {
                            Settings.HOLD_CAMERA_ROLL_PROCESSING.save(checked);
                            Settings.HOLD_MOTION_SENSORS.save(checked);
                        });
            }
            if (SettingsStatus.anonymousStoryViews()) {
                addToggle(activity, p, card, refreshers, "👁️", "View stories anonymously",
                        "Don't appear in the story viewer list",
                        Settings.VIEW_STORIES_ANONYMOUSLY, null);
            }
            if (SettingsStatus.storySeenButton()) {
                addToggle(activity, p, card, refreshers, "👀", "“Mark as seen” button",
                        "Eye button to mark a story seen while anonymous",
                        Settings.MARK_STORIES_SEEN, null);
            }
        }

        TextView tip = new TextView(activity);
        tip.setText("Tip: long-press the Facebook logo anytime to reopen these settings. Changes apply instantly.");
        tip.setTextSize(12);
        tip.setTextColor(p.textSecondary);
        tip.setPadding(0, Math.round(6 * density), 0, 0);
        container.addView(tip);

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(p.pageBg);
        scroll.addView(container);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(root)
                .setPositiveButton("Close", null)
                .create();
        dialog.show();
        // Match the page background so dialog corners don't show the default white.
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(roundRect(p.pageBg, 0, density));
        }
    }

    private interface OnToggle {
        void onChanged(boolean checked);
    }

    private static View header(Context context, Palette p, float density, int pad) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(pad, Math.round(20 * density), pad, Math.round(10 * density));

        TextView title = new TextView(context);
        title.setText("simpleApp Facebook");
        title.setTextSize(20);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setTextColor(p.textPrimary);
        header.addView(title);

        TextView subtitle = new TextView(context);
        subtitle.setText("Tap a switch to turn a feature on or off");
        subtitle.setTextSize(13);
        subtitle.setTextColor(p.textSecondary);
        subtitle.setPadding(0, Math.round(2 * density), 0, 0);
        header.addView(subtitle);
        return header;
    }

    private static View safeModeBanner(Activity activity, Palette p, float density,
                                       List<Runnable> refreshers) {
        LinearLayout banner = new LinearLayout(activity);
        banner.setOrientation(LinearLayout.VERTICAL);
        banner.setPadding(Math.round(14 * density), Math.round(12 * density),
                Math.round(14 * density), Math.round(12 * density));
        banner.setBackground(roundRect(Color.rgb(0xFD, 0xE7, 0xE9), Math.round(12 * density), density));

        TextView notice = new TextView(activity);
        notice.setText("⚠️ Safe mode paused all features after repeated crashes.");
        notice.setTextSize(13);
        notice.setTextColor(Color.rgb(0x8A, 0x1F, 0x2D));
        banner.addView(notice);

        Button resumeButton = new Button(activity);
        resumeButton.setText("Resume all features");
        resumeButton.setTextColor(ACCENT);
        resumeButton.setOnClickListener(v -> {
            HushfeedPause.turnBackOn(activity);
            for (Runnable refresh : refreshers) refresh.run();
            banner.setVisibility(View.GONE);
        });
        banner.addView(resumeButton);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Math.round(14 * density);
        banner.setLayoutParams(lp);
        return banner;
    }

    /** Adds an uppercase section header plus an empty card; returns the card to fill. */
    private static LinearLayout section(Context context, Palette p, LinearLayout parent,
                                        String title, float density, int pad) {
        TextView header = new TextView(context);
        header.setText(title.toUpperCase());
        header.setTextSize(12.5f);
        header.setTypeface(header.getTypeface(), android.graphics.Typeface.BOLD);
        header.setTextColor(p.textSecondary);
        header.setLetterSpacing(0.08f);
        header.setPadding(0, Math.round(14 * density), 0, Math.round(6 * density));
        parent.addView(header);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRect(p.cardBg, Math.round(14 * density), density));
        parent.addView(card);
        return card;
    }

    private static void addToggle(
            Context context,
            Palette p,
            LinearLayout card,
            List<Runnable> refreshers,
            String icon,
            String title,
            String summary,
            BooleanSetting setting,
            OnToggle extra
    ) {
        float density = context.getResources().getDisplayMetrics().density;
        int rowPadV = Math.round(12 * density);
        int rowPadH = Math.round(14 * density);

        if (card.getChildCount() > 0) {
            View divider = new View(context);
            divider.setBackgroundColor(p.divider);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(density)));
            dlp.leftMargin = rowPadH + Math.round(40 * density);
            dlp.rightMargin = rowPadH;
            card.addView(divider, dlp);
        }

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(rowPadH, rowPadV, rowPadH, rowPadV);
        row.setClickable(true);
        row.setFocusable(true);
        TypedValue selectableBg = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, selectableBg, true)
                && selectableBg.resourceId != 0) {
            row.setBackgroundResource(selectableBg.resourceId);
        }

        // Icon in a soft-blue circle.
        TextView iconView = new TextView(context);
        iconView.setText(icon);
        iconView.setTextSize(17);
        iconView.setGravity(Gravity.CENTER);
        int iconSize = Math.round(40 * density);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(p.iconBg);
        iconView.setBackground(circle);
        iconView.setLayoutParams(new LinearLayout.LayoutParams(iconSize, iconSize));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextSize(15);
        titleView.setTypeface(titleView.getTypeface(), android.graphics.Typeface.BOLD);
        titleView.setTextColor(p.textPrimary);
        texts.addView(titleView);

        TextView desc = new TextView(context);
        desc.setText(summary);
        desc.setTextSize(12.5f);
        desc.setTextColor(p.textSecondary);
        desc.setPadding(0, Math.round(2 * density), 0, 0);
        texts.addView(desc);

        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = Math.round(12 * density);
        textLp.rightMargin = Math.round(10 * density);
        texts.setLayoutParams(textLp);

        Switch toggle = new Switch(context);
        toggle.setContentDescription(title);
        toggle.setChecked(setting.get());
        toggle.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Color.WHITE, Color.rgb(0x8A, 0x8D, 0x91)}));
        toggle.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{ACCENT, Color.rgb(0xBD, 0xBE, 0xC2)}));
        toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked && HushfeedPause.isPaused()) {
                HushfeedPause.turnBackOn(context);
            }
            setting.save(isChecked);
            if (extra != null) extra.onChanged(isChecked);
        });
        refreshers.add(() -> toggle.setChecked(setting.get()));

        // Whole row (and its text) acts as the switch's big touch target.
        row.setOnClickListener(v -> toggle.setChecked(!toggle.isChecked()));

        row.addView(iconView);
        row.addView(texts);
        row.addView(toggle);
        card.addView(row);
    }

    private static GradientDrawable roundRect(int color, int radiusPx, float density) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(radiusPx > 0 ? radiusPx : Math.round(16 * density));
        return d;
    }
}
