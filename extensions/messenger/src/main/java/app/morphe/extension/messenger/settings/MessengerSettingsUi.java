package app.morphe.extension.messenger.settings;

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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.settings.BooleanSetting;

/**
 * In-app minimal settings dialog for simpleApp Messenger patches, opened by
 * long-pressing the Messenger logo at the top of Chats.
 */
public final class MessengerSettingsUi {
    private static final int ACCENT = Color.rgb(0x00, 0x84, 0xFF); // Messenger blue

    private MessengerSettingsUi() {
    }

    private static final class Palette {
        final int pageBg, cardBg, divider, textPrimary, textSecondary, iconBg;

        Palette(boolean dark) {
            pageBg = dark ? Color.rgb(0x18, 0x19, 0x1A) : Color.rgb(0xF0, 0xF2, 0xF5);
            cardBg = dark ? Color.rgb(0x24, 0x25, 0x26) : Color.WHITE;
            divider = dark ? Color.rgb(0x3A, 0x3B, 0x3C) : Color.rgb(0xE4, 0xE6, 0xEB);
            textPrimary = dark ? Color.rgb(0xE4, 0xE6, 0xEB) : Color.rgb(0x1C, 0x1E, 0x21);
            textSecondary = dark ? Color.rgb(0xB0, 0xB3, 0xB8) : Color.rgb(0x65, 0x67, 0x6B);
            iconBg = dark ? Color.rgb(0x24, 0x38, 0x52) : Color.rgb(0xE7, 0xF3, 0xFF);
        }
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        try {
            showInternal(activity);
        } catch (Throwable failure) {
            Logger.printException(() -> "MessengerSettingsUi: failed to show dialog", failure);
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

        if (SettingsStatus.hideChatAds()) {
            LinearLayout adsCard = section(activity, p, container, "Ads", density);
            addToggle(activity, p, adsCard, refreshers, "🛑",
                    "Hide ads in chats",
                    "Hide ad banners and promotions in chats & the inbox",
                    Settings.HIDE_CHAT_ADS);
        }

        if (SettingsStatus.hideReadReceipts() || SettingsStatus.markReadButton()
                || SettingsStatus.hideTypingIndicator() || SettingsStatus.allowScreenshots()
                || SettingsStatus.appearOffline() || SettingsStatus.hidePeopleYouMayKnow()
                || SettingsStatus.hideMetaAiButton() || SettingsStatus.viewStoriesAnonymously()) {
            LinearLayout privacyCard = section(activity, p, container, "Privacy", density);
            if (SettingsStatus.hideReadReceipts()) {
                addToggle(activity, p, privacyCard, refreshers, "👁️",
                        "Hide read receipts",
                        "Don't send \"Seen\" when opening conversations",
                        Settings.HIDE_READ_RECEIPTS);
            }
            if (SettingsStatus.markReadButton()) {
                addToggle(activity, p, privacyCard, refreshers, "✓",
                        "Mark as read button",
                        "Show a mark as read button in the chat top bar",
                        Settings.MARK_READ_BUTTON);
            }
            if (SettingsStatus.hideTypingIndicator()) {
                addToggle(activity, p, privacyCard, refreshers, "⌨️",
                        "Hide typing indicator",
                        "Hide \"typing...\" status (standard & end-to-end encrypted chats)",
                        Settings.HIDE_TYPING_INDICATOR);
            }
            if (SettingsStatus.allowScreenshots()) {
                addToggle(activity, p, privacyCard, refreshers, "📸",
                        "Allow screenshots",
                        "Allow screenshots & screen recording in secret chats and disappearing messages",
                        Settings.ALLOW_SCREENSHOTS);
            }
            if (SettingsStatus.appearOffline()) {
                addToggle(activity, p, privacyCard, refreshers, "🕵️",
                        "Appear offline",
                        "Always appear offline to others",
                        Settings.APPEAR_OFFLINE);
            }
            if (SettingsStatus.hidePeopleYouMayKnow()) {
                addToggle(activity, p, privacyCard, refreshers, "🚫",
                        "Hide People You May Know",
                        "Hide friend suggestion cards in Messenger",
                        Settings.HIDE_PEOPLE_YOU_MAY_KNOW);
            }
            if (SettingsStatus.hideMetaAiButton()) {
                addToggle(activity, p, privacyCard, refreshers, "🤖",
                        "Hide Meta AI button",
                        "Don't show the Meta AI button next to the search box at the top of the Chats tab",
                        Settings.HIDE_META_AI_BUTTON);
            }
            if (SettingsStatus.viewStoriesAnonymously()) {
                addToggle(activity, p, privacyCard, refreshers, "🕵️",
                        "View stories anonymously",
                        "Don't send a \"Seen\" report when you open Messenger stories",
                        Settings.VIEW_STORIES_ANONYMOUSLY);
            }
        }

        TextView tip = new TextView(activity);
        tip.setText("Tip: Long-press the Messenger logo at the top of Chats to reopen these settings.");
        tip.setTextSize(12);
        tip.setTextColor(p.textSecondary);
        tip.setPadding(0, Math.round(8 * density), 0, 0);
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
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(roundRect(p.pageBg, 0, density));
        }
    }

    private static View header(Context context, Palette p, float density, int pad) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(pad, Math.round(20 * density), pad, Math.round(10 * density));

        TextView title = new TextView(context);
        title.setText("simpleApp Messenger");
        title.setTextSize(20);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setTextColor(p.textPrimary);
        header.addView(title);

        TextView subtitle = new TextView(context);
        subtitle.setText("Tap a switch to toggle a feature");
        subtitle.setTextSize(13);
        subtitle.setTextColor(p.textSecondary);
        subtitle.setPadding(0, Math.round(2 * density), 0, 0);
        header.addView(subtitle);
        return header;
    }

    private static LinearLayout section(Context context, Palette p, LinearLayout parent,
                                        String title, float density) {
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
            BooleanSetting setting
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
        toggle.setOnCheckedChangeListener((buttonView, isChecked) -> setting.save(isChecked));
        refreshers.add(() -> toggle.setChecked(setting.get()));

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
