package app.morphe.extension.gboard.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * In-app settings overlay for Gboard patches (tracker blocker + text shortcuts manager).
 * Uses pure Android Views so it works across any Gboard version without resource ID dependencies.
 */
public final class GboardSettingsUi {
    private static final String PILL_TAG = "simpleapp_gboard_settings_pill";

    private GboardSettingsUi() {}

    public static void attachToSettingsActivity(@Nullable final android.content.Context context) {
        if (!(context instanceof Activity)) return;
        final Activity activity = (Activity) context;
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        final View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
                        if (!(decor instanceof FrameLayout)) return;
                        if (decor.findViewWithTag(PILL_TAG) != null) return;

                    TextView pill = new TextView(activity);
                    pill.setTag(PILL_TAG);
                    pill.setText("Gõ tắt & Chặn theo dõi");
                    pill.setTextColor(Color.WHITE);
                    pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    pill.setTypeface(Typeface.DEFAULT_BOLD);
                    pill.setPadding(dp(activity, 16), dp(activity, 10), dp(activity, 16), dp(activity, 10));

                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(0xFF1A73E8);
                    bg.setCornerRadius(dp(activity, 24));
                    pill.setBackground(bg);
                    pill.setElevation(dp(activity, 6));

                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.gravity = Gravity.BOTTOM | Gravity.END;
                    lp.rightMargin = dp(activity, 16);
                    lp.bottomMargin = dp(activity, 56);

                    pill.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showSettingsDialog(activity);
                        }
                    });

                    ((FrameLayout) decor).addView(pill, lp);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    public static void showSettingsDialog(final Activity activity) {
        if (activity == null || activity.isFinishing()) return;

        ScrollView scroll = new ScrollView(activity);
        final LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 12));
        scroll.addView(root);

        addSwitchRow(
                activity,
                root,
                "Chặn trình theo dõi Google & Gboard",
                "Tắt dịch vụ huấn luyện ngầm (:train), Primes, Phenotype, Clearcut & WorkManager định kỳ",
                GboardSettings.isTrackersDisabled(activity),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        GboardSettings.setTrackersDisabled(activity, isChecked);
                    }
                });

        addSwitchRow(
                activity,
                root,
                "Bật tính năng gõ tắt",
                "Tự động thay thế từ viết tắt (VD: ko → không)",
                GboardSettings.isTextShortcutsEnabled(activity),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        GboardSettings.setTextShortcutsEnabled(activity, isChecked);
                    }
                });

        addSwitchRow(
                activity,
                root,
                "Tự động bung khi bấm Space / dấu câu",
                "Nhấn Backspace ngay sau khi bung để hoàn tác về từ tắt gốc",
                GboardSettings.isAutoExpandOnSpace(activity),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        GboardSettings.setAutoExpandOnSpace(activity, isChecked);
                    }
                });

        TextView header = new TextView(activity);
        header.setText("Danh sách từ gõ tắt");
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setPadding(0, dp(activity, 12), 0, dp(activity, 8));
        root.addView(header);

        final LinearLayout listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(listContainer);

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                listContainer.removeAllViews();
                final List<GboardSettings.ShortcutEntry> entries = GboardSettings.loadEntries(activity);
                for (int i = 0; i < entries.size(); i++) {
                    final GboardSettings.ShortcutEntry entry = entries.get(i);
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(activity, 8), dp(activity, 10), dp(activity, 8), dp(activity, 10));

                    TextView label = new TextView(activity);
                    label.setText(entry.shortcut + "  →  " + entry.phrase);
                    label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView editHint = new TextView(activity);
                    editHint.setText("Sửa");
                    editHint.setTextColor(0xFF1A73E8);
                    editHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    row.addView(editHint);

                    row.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showShortcutEditorDialog(activity, entries, entry, rebuild[0]);
                        }
                    });
                    listContainer.addView(row);
                }
            }
        };
        rebuild[0].run();

        new AlertDialog.Builder(activity)
                .setTitle("simpleApp · Gboard")
                .setView(scroll)
                .setPositiveButton("Thêm từ tắt", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        showShortcutEditorDialog(activity, GboardSettings.loadEntries(activity), null, new Runnable() {
                            @Override
                            public void run() {
                                showSettingsDialog(activity);
                            }
                        });
                    }
                })
                .setNeutralButton("Khôi phục mặc định", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        GboardSettings.resetDefaults(activity);
                        Toast.makeText(activity, "Đã khôi phục danh sách gõ tắt mặc định", Toast.LENGTH_SHORT).show();
                        showSettingsDialog(activity);
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private static void showShortcutEditorDialog(
            final Activity activity,
            final List<GboardSettings.ShortcutEntry> currentList,
            @Nullable final GboardSettings.ShortcutEntry editing,
            @Nullable final Runnable onChanged) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 8));

        final EditText keyInput = new EditText(activity);
        keyInput.setHint("Từ gõ tắt (VD: ko, dc, sdt)");
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keyInput.setSingleLine(true);

        final EditText phraseInput = new EditText(activity);
        phraseInput.setHint("Cụm từ thay thế (VD: không)");
        phraseInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);

        if (editing != null) {
            keyInput.setText(editing.shortcut);
            phraseInput.setText(editing.phrase);
        }

        box.addView(keyInput);
        box.addView(phraseInput);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(editing == null ? "Thêm từ gõ tắt" : "Sửa từ gõ tắt")
                .setView(box)
                .setPositiveButton("Lưu", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String key = keyInput.getText().toString().trim();
                        String phrase = phraseInput.getText().toString();
                        if (!GboardSettings.isValidShortcutKey(key) || !GboardSettings.isValidPhrase(phrase)) {
                            Toast.makeText(activity, "Từ tắt không hợp lệ hoặc bị trống", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        List<GboardSettings.ShortcutEntry> next = new ArrayList<>();
                        for (GboardSettings.ShortcutEntry e : currentList) {
                            if (editing != null && e.shortcut.equals(editing.shortcut)) {
                                continue;
                            }
                            if (e.shortcut.equals(key)) {
                                continue;
                            }
                            next.add(e);
                        }
                        next.add(0, new GboardSettings.ShortcutEntry(key, phrase));
                        GboardSettings.saveEntries(activity, next);
                        if (onChanged != null) onChanged.run();
                    }
                })
                .setNegativeButton("Huỷ", null);

        if (editing != null) {
            builder.setNeutralButton("Xoá", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    List<GboardSettings.ShortcutEntry> next = new ArrayList<>();
                    for (GboardSettings.ShortcutEntry e : currentList) {
                        if (!e.shortcut.equals(editing.shortcut)) {
                            next.add(e);
                        }
                    }
                    GboardSettings.saveEntries(activity, next);
                    if (onChanged != null) onChanged.run();
                }
            });
        }

        builder.show();
    }

    private static void addSwitchRow(
            Activity activity,
            LinearLayout parent,
            String title,
            String summary,
            boolean checked,
            CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(activity, 8), 0, dp(activity, 8));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(activity);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(titleView);

        TextView summaryView = new TextView(activity);
        summaryView.setText(summary);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        summaryView.setAlpha(0.75f);
        texts.addView(summaryView);

        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch toggle = new Switch(activity);
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener(listener);
        row.addView(toggle);

        parent.addView(row);
    }

    private static int dp(Activity activity, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                activity.getResources().getDisplayMetrics()));
    }
}
