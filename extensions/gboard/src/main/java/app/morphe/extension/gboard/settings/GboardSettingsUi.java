package app.morphe.extension.gboard.settings;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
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
 * Uses custom fixed-header / scrollable-body / fixed-footer Dialogs so Gboard's Material 3
 * AlertDialog theme overrides cannot clip buttons or overlap content.
 */
public final class GboardSettingsUi {
    private static final String PILL_TAG = "simpleapp_gboard_settings_pill";

    private static final class Palette {
        final boolean dark;
        final int surface;
        final int card;
        final int border;
        final int textPrimary;
        final int textSecondary;
        final int accent;
        final int danger;
        final int subtleBtnBg;

        Palette(Activity activity) {
            int night = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            this.dark = night == Configuration.UI_MODE_NIGHT_YES;
            if (dark) {
                this.surface = 0xFF1C1C20;
                this.card = 0xFF28282E;
                this.border = 0xFF3A3A44;
                this.textPrimary = 0xFFF2F2F7;
                this.textSecondary = 0xFFAEAEB6;
                this.accent = 0xFF4C8DF6;
                this.danger = 0xFFFF6B6B;
                this.subtleBtnBg = 0xFF32323A;
            } else {
                this.surface = 0xFFF8F9FC;
                this.card = 0xFFFFFFFF;
                this.border = 0xFFE2E6EE;
                this.textPrimary = 0xFF1A1C1E;
                this.textSecondary = 0xFF5F6368;
                this.accent = 0xFF1A73E8;
                this.danger = 0xFFD93025;
                this.subtleBtnBg = 0xFFE8EDF5;
            }
        }
    }

    private GboardSettingsUi() {}

    public static void attachToSettingsActivity(@Nullable final android.content.Context context) {
        if (!(context instanceof Activity)) return;
        final Activity activity = (Activity) context;
        try {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        final View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
                        if (!(decor instanceof FrameLayout)) return;
                        if (decor.findViewWithTag(PILL_TAG) != null) return;

                        TextView pill = new TextView(activity);
                        pill.setTag(PILL_TAG);
                        pill.setText("simpleApp Setting");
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

        final Palette p = new Palette(activity);
        final Dialog dialog = createCleanDialog(activity);

        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int dialogWidth = Math.min(dm.widthPixels - dp(activity, 24), dp(activity, 460));
        int maxDialogHeight = Math.round(dm.heightPixels * 0.82f);

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackground(roundedBox(p.surface, p.border, dp(activity, 22), dp(activity, 1)));

        // --- Fixed Header ---
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(activity, 20), dp(activity, 16), dp(activity, 14), dp(activity, 12));

        TextView title = new TextView(activity);
        title.setText("simpleApp · Gboard");
        title.setTextColor(p.textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = buildPillButton(activity, "Đóng", p.textPrimary, p.subtleBtnBg, 12, 6);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        header.addView(closeBtn);
        container.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        container.addView(divider(activity, p.border));

        // --- Scrollable Body ---
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(false);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 12));
        scroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Settings switches card
        LinearLayout switchesCard = new LinearLayout(activity);
        switchesCard.setOrientation(LinearLayout.VERTICAL);
        switchesCard.setBackground(roundedBox(p.card, p.border, dp(activity, 16), dp(activity, 1)));
        switchesCard.setPadding(dp(activity, 14), dp(activity, 6), dp(activity, 14), dp(activity, 6));

        addSwitchRow(
                activity,
                p,
                switchesCard,
                "Chặn trình theo dõi Google & Gboard",
                "Tắt dịch vụ huấn luyện ngầm (:train), Primes, Phenotype & job nền",
                GboardSettings.isTrackersDisabled(activity),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        GboardSettings.setTrackersDisabled(activity, isChecked);
                    }
                });

        switchesCard.addView(divider(activity, p.border));

        addSwitchRow(
                activity,
                p,
                switchesCard,
                "Bật tính năng gõ tắt",
                "Tự động thay thế từ viết tắt (VD: ko → không)",
                GboardSettings.isTextShortcutsEnabled(activity),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        GboardSettings.setTextShortcutsEnabled(activity, isChecked);
                    }
                });

        switchesCard.addView(divider(activity, p.border));

        addSwitchRow(
                activity,
                p,
                switchesCard,
                "Tự động bung khi bấm Space / dấu câu",
                "Bấm Backspace ngay sau khi bung để hoàn tác về từ tắt gốc",
                GboardSettings.isAutoExpandOnSpace(activity),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        GboardSettings.setAutoExpandOnSpace(activity, isChecked);
                    }
                });

        switchesCard.addView(divider(activity, p.border));

        addSwitchRow(
                activity,
                p,
                switchesCard,
                "Học thói quen từ vựng & tự sửa",
                "Ghi nhớ từ vựng, cụm N-gram và cặp xoá-gõ-lại cục bộ (chờ 25 giây tránh học từ sai)",
                GboardSettings.isHabitLearningEnabled(activity),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        GboardSettings.setHabitLearningEnabled(activity, isChecked);
                    }
                });

        switchesCard.addView(divider(activity, p.border));

        LinearLayout habitsRow = new LinearLayout(activity);
        habitsRow.setOrientation(LinearLayout.HORIZONTAL);
        habitsRow.setGravity(Gravity.CENTER_VERTICAL);
        habitsRow.setPadding(0, dp(activity, 12), 0, dp(activity, 12));

        TextView habitsTitle = new TextView(activity);
        habitsTitle.setText("Dữ liệu thói quen đã học");
        habitsTitle.setTextColor(p.textPrimary);
        habitsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        habitsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        habitsRow.addView(habitsTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView habitsAction = buildPillButton(activity, "Xem chi tiết ›", p.accent, p.subtleBtnBg, 12, 6);
        habitsRow.addView(habitsAction);

        View.OnClickListener openHabits = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                GboardHabitsUi.showHabitsOverviewDialog(activity);
            }
        };
        habitsRow.setOnClickListener(openHabits);
        habitsAction.setOnClickListener(openHabits);
        switchesCard.addView(habitsRow);

        switchesCard.addView(divider(activity, p.border));

        addSwitchRow(
                activity,
                p,
                switchesCard,
                "Lưu clipboard không tự xoá",
                "Tắt tự xoá sau 1 giờ của Gboard, luôn giữ các mục gần đây nhất",
                GboardSettings.isClipboardKeepEnabled(activity),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        GboardSettings.setClipboardKeepEnabled(activity, isChecked);
                    }
                });

        LinearLayout clipCountRow = new LinearLayout(activity);
        clipCountRow.setOrientation(LinearLayout.HORIZONTAL);
        clipCountRow.setGravity(Gravity.CENTER_VERTICAL);
        clipCountRow.setPadding(0, dp(activity, 4), 0, dp(activity, 10));

        TextView clipCountLabel = new TextView(activity);
        clipCountLabel.setText("Số mục gần đây");
        clipCountLabel.setTextColor(p.textSecondary);
        clipCountLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        clipCountRow.addView(clipCountLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final int[] countOptions = new int[] { 10, 20, 30, 50 };
        final TextView[] countPills = new TextView[countOptions.length];
        final int[] selectedCount = new int[] { GboardSettings.getClipboardMaxCount(activity) };
        for (int i = 0; i < countOptions.length; i++) {
            final int opt = countOptions[i];
            final int idx = i;
            boolean isSel = selectedCount[0] == opt;
            TextView chip = buildPillButton(
                    activity,
                    String.valueOf(opt),
                    isSel ? Color.WHITE : p.textPrimary,
                    isSel ? p.accent : p.subtleBtnBg,
                    10,
                    5);
            countPills[idx] = chip;
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.leftMargin = dp(activity, 6);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedCount[0] = opt;
                    GboardSettings.setClipboardMaxCount(activity, opt);
                    for (int j = 0; j < countPills.length; j++) {
                        boolean active = countOptions[j] == opt;
                        countPills[j].setTextColor(active ? Color.WHITE : p.textPrimary);
                        GradientDrawable bg = new GradientDrawable();
                        bg.setColor(active ? p.accent : p.subtleBtnBg);
                        bg.setCornerRadius(dp(activity, 18));
                        countPills[j].setBackground(bg);
                    }
                }
            });
            clipCountRow.addView(chip, cLp);
        }
        switchesCard.addView(clipCountRow);

        switchesCard.addView(divider(activity, p.border));

        addSwitchRow(
                activity,
                p,
                switchesCard,
                "Vuốt xuống để ẩn bàn phím",
                "Vuốt nhanh xuống trên bàn phím để đóng bàn phím (giống GBrams)",
                GboardSettings.isSwipeDownHideEnabled(activity),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        GboardSettings.setSwipeDownHideEnabled(activity, isChecked);
                    }
                });

        body.addView(switchesCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Shortcuts section title
        TextView listHeader = new TextView(activity);
        listHeader.setText("Danh sách từ gõ tắt");
        listHeader.setTextColor(p.textPrimary);
        listHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        listHeader.setTypeface(Typeface.DEFAULT_BOLD);
        listHeader.setPadding(dp(activity, 4), dp(activity, 16), dp(activity, 4), dp(activity, 8));
        body.addView(listHeader);

        final LinearLayout listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                listContainer.removeAllViews();
                final List<GboardSettings.ShortcutEntry> entries = GboardSettings.loadEntries(activity);
                if (entries.isEmpty()) {
                    TextView empty = new TextView(activity);
                    empty.setText("Chưa có từ gõ tắt nào. Nhấn \"+ Thêm từ tắt\" bên dưới để tạo mới.");
                    empty.setTextColor(p.textSecondary);
                    empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    empty.setPadding(dp(activity, 8), dp(activity, 12), dp(activity, 8), dp(activity, 12));
                    listContainer.addView(empty);
                    return;
                }

                for (int i = 0; i < entries.size(); i++) {
                    final GboardSettings.ShortcutEntry entry = entries.get(i);
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setBackground(roundedBox(p.card, p.border, dp(activity, 12), dp(activity, 1)));
                    row.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 10), dp(activity, 10));

                    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rowLp.bottomMargin = dp(activity, 8);

                    LinearLayout textCol = new LinearLayout(activity);
                    textCol.setOrientation(LinearLayout.VERTICAL);

                    TextView keyView = new TextView(activity);
                    keyView.setText(entry.shortcut);
                    keyView.setTextColor(p.textPrimary);
                    keyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                    keyView.setTypeface(Typeface.DEFAULT_BOLD);
                    textCol.addView(keyView);

                    TextView phraseView = new TextView(activity);
                    phraseView.setText("→ " + entry.phrase);
                    phraseView.setTextColor(p.textSecondary);
                    phraseView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    textCol.addView(phraseView);

                    row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView editBtn = buildPillButton(activity, "Sửa", p.accent, p.subtleBtnBg, 12, 6);
                    editBtn.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showShortcutEditorDialog(activity, entries, entry, rebuild[0]);
                        }
                    });
                    row.addView(editBtn);

                    TextView delBtn = buildPillButton(activity, "Xoá", p.danger, p.subtleBtnBg, 12, 6);
                    LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    delLp.leftMargin = dp(activity, 6);
                    delBtn.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            List<GboardSettings.ShortcutEntry> next = new ArrayList<>();
                            for (GboardSettings.ShortcutEntry e : entries) {
                                if (!e.shortcut.equals(entry.shortcut)) {
                                    next.add(e);
                                }
                            }
                            GboardSettings.saveEntries(activity, next);
                            rebuild[0].run();
                        }
                    });
                    row.addView(delBtn, delLp);

                    row.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showShortcutEditorDialog(activity, entries, entry, rebuild[0]);
                        }
                    });
                    listContainer.addView(row, rowLp);
                }
            }
        };
        rebuild[0].run();

        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        container.addView(scroll, scrollLp);

        container.addView(divider(activity, p.border));

        // --- Fixed Footer ---
        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 14));

        TextView resetBtn = buildPillButton(activity, "Mặc định", p.textPrimary, p.subtleBtnBg, 14, 10);
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                GboardSettings.resetDefaults(activity);
                rebuild[0].run();
                Toast.makeText(activity, "Đã khôi phục danh sách gõ tắt mặc định", Toast.LENGTH_SHORT).show();
            }
        });
        footer.addView(resetBtn);

        View spacer = new View(activity);
        footer.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView addBtn = buildPillButton(activity, "+ Thêm từ tắt", Color.WHITE, p.accent, 18, 10);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showShortcutEditorDialog(activity, GboardSettings.loadEntries(activity), null, rebuild[0]);
            }
        });
        footer.addView(addBtn);

        container.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dialog.setContentView(container, new ViewGroup.LayoutParams(dialogWidth, maxDialogHeight));
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(dialogWidth, maxDialogHeight);
        }
    }

    private static void showShortcutEditorDialog(
            final Activity activity,
            final List<GboardSettings.ShortcutEntry> currentList,
            @Nullable final GboardSettings.ShortcutEntry editing,
            @Nullable final Runnable onChanged) {
        final Palette p = new Palette(activity);
        final Dialog dialog = createCleanDialog(activity);

        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int dialogWidth = Math.min(dm.widthPixels - dp(activity, 32), dp(activity, 420));

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedBox(p.surface, p.border, dp(activity, 20), dp(activity, 1)));
        card.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 16));

        TextView title = new TextView(activity);
        title.setText(editing == null ? "Thêm từ gõ tắt" : "Sửa từ gõ tắt");
        title.setTextColor(p.textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        TextView keyLabel = new TextView(activity);
        keyLabel.setText("Từ gõ tắt (không dấu cách)");
        keyLabel.setTextColor(p.textSecondary);
        keyLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        keyLabel.setPadding(0, dp(activity, 14), 0, dp(activity, 6));
        card.addView(keyLabel);

        final EditText keyInput = buildInput(activity, p, "VD: ko, dc, sdt");
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keyInput.setSingleLine(true);
        card.addView(keyInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView phraseLabel = new TextView(activity);
        phraseLabel.setText("Cụm từ thay thế");
        phraseLabel.setTextColor(p.textSecondary);
        phraseLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        phraseLabel.setPadding(0, dp(activity, 12), 0, dp(activity, 6));
        card.addView(phraseLabel);

        final EditText phraseInput = buildInput(activity, p, "VD: không");
        phraseInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        phraseInput.setSingleLine(false);
        phraseInput.setMaxLines(3);
        card.addView(phraseInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (editing != null) {
            keyInput.setText(editing.shortcut);
            phraseInput.setText(editing.phrase);
        }

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(activity, 18);

        if (editing != null) {
            TextView delBtn = buildPillButton(activity, "Xoá", p.danger, p.subtleBtnBg, 14, 10);
            delBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<GboardSettings.ShortcutEntry> next = new ArrayList<>();
                    for (GboardSettings.ShortcutEntry e : currentList) {
                        if (!e.shortcut.equals(editing.shortcut)) {
                            next.add(e);
                        }
                    }
                    GboardSettings.saveEntries(activity, next);
                    dialog.dismiss();
                    if (onChanged != null) onChanged.run();
                }
            });
            btnRow.addView(delBtn);
        }

        View spacer = new View(activity);
        btnRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView cancelBtn = buildPillButton(activity, "Huỷ", p.textPrimary, p.subtleBtnBg, 14, 10);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        btnRow.addView(cancelBtn);

        TextView saveBtn = buildPillButton(activity, "Lưu", Color.WHITE, p.accent, 18, 10);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        saveLp.leftMargin = dp(activity, 8);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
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
                dialog.dismiss();
                if (onChanged != null) onChanged.run();
            }
        });
        btnRow.addView(saveBtn, saveLp);

        card.addView(btnRow, btnRowLp);

        dialog.setContentView(card, new ViewGroup.LayoutParams(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    private static Dialog createCleanDialog(Activity activity) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        return dialog;
    }

    private static EditText buildInput(Activity activity, Palette p, String hint) {
        EditText edit = new EditText(activity);
        edit.setHint(hint);
        edit.setTextColor(p.textPrimary);
        edit.setHintTextColor(p.textSecondary);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        edit.setBackground(roundedBox(p.card, p.border, dp(activity, 12), dp(activity, 1)));
        edit.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        return edit;
    }

    private static TextView buildPillButton(
            Activity activity,
            String text,
            int textColor,
            int bgColor,
            int padHDp,
            int padVDp) {
        TextView btn = new TextView(activity);
        btn.setText(text);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(activity, padHDp), dp(activity, padVDp), dp(activity, padHDp), dp(activity, padVDp));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(activity, 18));
        btn.setBackground(bg);
        return btn;
    }

    private static GradientDrawable roundedBox(int fillColor, int strokeColor, int radiusPx, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) {
            d.setStroke(strokePx, strokeColor);
        }
        return d;
    }

    private static View divider(Activity activity, int color) {
        View v = new View(activity);
        v.setBackgroundColor(color);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(activity, 1))));
        return v;
    }

    private static void addSwitchRow(
            Activity activity,
            Palette p,
            LinearLayout parent,
            String title,
            String summary,
            boolean checked,
            CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(activity, 10), 0, dp(activity, 10));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView titleView = new TextView(activity);
        titleView.setText(title);
        titleView.setTextColor(p.textPrimary);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(titleView);

        TextView summaryView = new TextView(activity);
        summaryView.setText(summary);
        summaryView.setTextColor(p.textSecondary);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        summaryView.setPadding(0, dp(activity, 2), dp(activity, 8), 0);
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
