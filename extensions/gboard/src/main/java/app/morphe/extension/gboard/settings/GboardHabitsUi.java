package app.morphe.extension.gboard.settings;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

import app.morphe.extension.gboard.habits.HabitLearner;

/**
 * Local Habit Data overview & detail browser (Vietnamese/English vocabulary, learned typo
 * corrections, N-gram context pairs, sentence density, search & single-item delete, reset).
 * Layout inspired by GBrams "Dữ liệu thói quen".
 */
public final class GboardHabitsUi {
    private GboardHabitsUi() {}

    public static void showHabitsOverviewDialog(final Activity activity) {
        if (activity == null || activity.isFinishing()) return;

        final boolean dark = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        final int surface = dark ? 0xFF1C1C20 : 0xFFF2F3F7;
        final int card = dark ? 0xFF28282E : 0xFFFFFFFF;
        final int border = dark ? 0xFF3A3A44 : 0xFFE2E6EE;
        final int textPrimary = dark ? 0xFFF2F2F7 : 0xFF1A1C1E;
        final int textSecondary = dark ? 0xFFAEAEB6 : 0xFF5F6368;
        final int accent = dark ? 0xFF4C8DF6 : 0xFF1A73E8;
        final int danger = dark ? 0xFFFF6B6B : 0xFFD93025;
        final int subtleBg = dark ? 0xFF32323A : 0xFFE8EDF5;

        final Dialog dialog = createCleanDialog(activity);
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int dialogWidth = Math.min(dm.widthPixels - dp(activity, 24), dp(activity, 460));
        int maxHeight = Math.round(dm.heightPixels * 0.84f);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedBox(surface, border, dp(activity, 22), dp(activity, 1)));

        // Fixed header
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(activity, 20), dp(activity, 16), dp(activity, 14), dp(activity, 12));

        TextView title = new TextView(activity);
        title.setText("Dữ liệu thói quen");
        title.setTextColor(textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = buildPill(activity, "Đóng", textPrimary, subtleBg, 12, 6);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        header.addView(closeBtn);
        root.addView(header);
        root.addView(divider(activity, border));

        ScrollView scroll = new ScrollView(activity);
        final LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 16));
        scroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = new Runnable() {
            @Override
            public void run() {
                body.removeAllViews();
                HabitLearner.StatsSummary s = HabitLearner.getStats(activity);

                // Section 1: Overview
                addSectionTitle(activity, body, "TỔNG QUAN DỮ LIỆU HỌC CÁ NHÂN (CHẠM ĐỂ XEM CHI TIẾT)", textSecondary);
                LinearLayout c1 = createCard(activity, card, border);
                addStatRow(activity, c1, "Từ vựng Tiếng Việt", s.viWords + " từ", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showWordListDialog(activity, "Từ vựng Tiếng Việt", Boolean.TRUE, renderRef[0]);
                    }
                });
                c1.addView(divider(activity, border));
                addStatRow(activity, c1, "Từ vựng Tiếng Anh / không dấu", s.enWords + " từ", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showWordListDialog(activity, "Từ vựng Tiếng Anh / không dấu", Boolean.FALSE, renderRef[0]);
                    }
                });
                c1.addView(divider(activity, border));
                addStatRow(activity, c1, "Cặp lỗi tự sửa đã ghi nhớ", s.correctionCount + " cặp", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showCorrectionListDialog(activity, renderRef[0]);
                    }
                });
                c1.addView(divider(activity, border));
                addStatRow(activity, c1, "Cụm từ ngữ cảnh (N-gram)", s.ngramCount + " cụm", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showNgramListDialog(activity, renderRef[0]);
                    }
                });
                c1.addView(divider(activity, border));
                addStatRow(activity, c1, "Số câu đã phân tích", s.sentencesAnalyzed + " câu", textPrimary, accent, null);
                body.addView(c1);

                TextView note = new TextView(activity);
                note.setText("Chạm vào từng mục để xem chi tiết, tìm kiếm hoặc xoá lẻ. Toàn bộ dữ liệu chỉ lưu cục bộ trên máy; từ mới chờ 25 giây mới ghi để tránh học nhầm từ gõ sai.");
                note.setTextColor(textSecondary);
                note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                note.setPadding(dp(activity, 4), dp(activity, 8), dp(activity, 4), dp(activity, 10));
                body.addView(note);

                // Section 2: Vocabulary Breakdown
                addSectionTitle(activity, body, "TỪ VỰNG ĐÃ GHI NHỚ", textSecondary);
                LinearLayout c2 = createCard(activity, card, border);
                addStatRow(activity, c2, "Tổng từ vựng đang lưu", s.totalWords + " từ", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showWordListDialog(activity, "Tất cả từ vựng đã học", null, renderRef[0]);
                    }
                });
                c2.addView(divider(activity, border));
                addStatRow(activity, c2, "Từ có dấu Tiếng Việt", s.accentedViWords + " từ", textPrimary, accent, null);
                c2.addView(divider(activity, border));
                addStatRow(activity, c2, "Từ không dấu & ngoại ngữ", s.unaccentedWords + " từ", textPrimary, accent, null);
                c2.addView(divider(activity, border));
                addStatRow(activity, c2, "Từ gõ thường xuyên (≥ 3 lần)", s.frequentWords + " từ", textPrimary, accent, null);
                body.addView(c2);

                // Section 3: Context & N-gram
                addSectionTitle(activity, body, "CỤM TỪ & NGỮ CẢNH TIẾP THEO", textSecondary);
                LinearLayout c3 = createCard(activity, card, border);
                addStatRow(activity, c3, "Liên kết từ tiếp theo (N-gram)", s.ngramCount + " cụm", textPrimary, accent, null);
                c3.addView(divider(activity, border));
                addStatRow(activity, c3, "Mẫu từ mở đầu câu", s.bosCount + " mẫu", textPrimary, accent, null);
                c3.addView(divider(activity, border));
                addStatRow(activity, c3, "Ngữ cảnh lặp lại cao (≥ 2 lần)", s.highFreqNgramCount + " cụm", textPrimary, accent, null);
                c3.addView(divider(activity, border));
                addStatRow(activity, c3, "Mật độ học trung bình",
                        String.format(Locale.US, "%.1f cụm/câu", s.avgDensity), textPrimary, accent, null);
                body.addView(c3);

                // Section 4: Data Management
                addSectionTitle(activity, body, "QUẢN LÝ DỮ LIỆU", textSecondary);
                LinearLayout c4 = createCard(activity, card, border);
                LinearLayout resetRow = new LinearLayout(activity);
                resetRow.setOrientation(LinearLayout.HORIZONTAL);
                resetRow.setGravity(Gravity.CENTER_VERTICAL);
                resetRow.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));

                LinearLayout resetTexts = new LinearLayout(activity);
                resetTexts.setOrientation(LinearLayout.VERTICAL);
                TextView rTitle = new TextView(activity);
                rTitle.setText("Xoá dữ liệu học thói quen");
                rTitle.setTextColor(danger);
                rTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                rTitle.setTypeface(Typeface.DEFAULT_BOLD);
                resetTexts.addView(rTitle);

                TextView rSub = new TextView(activity);
                rSub.setText("Đặt lại toàn bộ từ vựng, N-gram và cặp tự sửa về 0");
                rSub.setTextColor(textSecondary);
                rSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                resetTexts.addView(rSub);
                resetRow.addView(resetTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView resetBtn = buildPill(activity, "Đặt lại", danger, subtleBg, 14, 8);
                resetBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        HabitLearner.clearAll(activity);
                        renderRef[0].run();
                        Toast.makeText(activity, "Đã đặt lại toàn bộ dữ liệu thói quen về 0", Toast.LENGTH_SHORT).show();
                    }
                });
                resetRow.addView(resetBtn);
                c4.addView(resetRow);
                body.addView(c4);
            }
        };
        renderRef[0].run();

        dialog.setContentView(root, new ViewGroup.LayoutParams(dialogWidth, maxHeight));
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) w.setLayout(dialogWidth, maxHeight);
    }

    private static void showWordListDialog(
            final Activity activity,
            final String titleText,
            final Boolean viOnly,
            final Runnable onChanged) {
        showSearchableListDialog(activity, titleText, new ListProvider() {
            @Override
            public void populate(LinearLayout container, String query, final Runnable refresh) {
                List<HabitLearner.WordStat> items = HabitLearner.listWords(activity, viOnly);
                String q = query.toLowerCase(Locale.ROOT);
                int shown = 0;
                for (final HabitLearner.WordStat item : items) {
                    if (!q.isEmpty() && !item.word.toLowerCase(Locale.ROOT).contains(q)) continue;
                    addDeletableDetailRow(activity, container, item.word, item.count + " lần", new Runnable() {
                        @Override
                        public void run() {
                            HabitLearner.deleteWord(activity, item.word);
                            refresh.run();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                    if (++shown >= 200) break;
                }
                if (shown == 0) addEmptyHint(activity, container, "Không có dữ liệu phù hợp.");
            }
        });
    }

    private static void showNgramListDialog(final Activity activity, final Runnable onChanged) {
        showSearchableListDialog(activity, "Cụm từ ngữ cảnh (N-gram)", new ListProvider() {
            @Override
            public void populate(LinearLayout container, String query, final Runnable refresh) {
                List<HabitLearner.NgramStat> items = HabitLearner.listNgrams(activity);
                String q = query.toLowerCase(Locale.ROOT);
                int shown = 0;
                for (final HabitLearner.NgramStat item : items) {
                    if (!q.isEmpty() && !item.pair.toLowerCase(Locale.ROOT).contains(q)) continue;
                    addDeletableDetailRow(activity, container, item.pair, item.count + " lần", new Runnable() {
                        @Override
                        public void run() {
                            HabitLearner.deleteNgram(activity, item.pair);
                            refresh.run();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                    if (++shown >= 200) break;
                }
                if (shown == 0) addEmptyHint(activity, container, "Chưa có cụm ngữ cảnh nào.");
            }
        });
    }

    private static void showCorrectionListDialog(final Activity activity, final Runnable onChanged) {
        showSearchableListDialog(activity, "Cặp lỗi tự sửa đã ghi nhớ", new ListProvider() {
            @Override
            public void populate(LinearLayout container, String query, final Runnable refresh) {
                List<HabitLearner.CorrectionRule> items = HabitLearner.listCorrections(activity);
                String q = query.toLowerCase(Locale.ROOT);
                int shown = 0;
                for (final HabitLearner.CorrectionRule item : items) {
                    String label = item.typo + " → " + item.correction;
                    if (!q.isEmpty() && !label.toLowerCase(Locale.ROOT).contains(q)) continue;
                    addDeletableDetailRow(activity, container, label, "Tự sửa", new Runnable() {
                        @Override
                        public void run() {
                            HabitLearner.deleteCorrection(activity, item.typo);
                            refresh.run();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                    if (++shown >= 200) break;
                }
                if (shown == 0) {
                    addEmptyHint(activity, container,
                            "Chưa có cặp lỗi tự sửa nào. Khi bạn xoá một từ gõ sai rồi gõ lại từ đúng, quy tắc sẽ tự được ghi nhớ tại đây.");
                }
            }
        });
    }

    private interface ListProvider {
        void populate(LinearLayout container, String query, Runnable refresh);
    }

    private static void showSearchableListDialog(
            final Activity activity,
            final String titleText,
            final ListProvider provider) {
        final boolean dark = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        final int surface = dark ? 0xFF1C1C20 : 0xFFF2F3F7;
        final int card = dark ? 0xFF28282E : 0xFFFFFFFF;
        final int border = dark ? 0xFF3A3A44 : 0xFFE2E6EE;
        final int textPrimary = dark ? 0xFFF2F2F7 : 0xFF1A1C1E;
        final int textSecondary = dark ? 0xFFAEAEB6 : 0xFF5F6368;
        final int subtleBg = dark ? 0xFF32323A : 0xFFE8EDF5;

        final Dialog dialog = createCleanDialog(activity);
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int dialogWidth = Math.min(dm.widthPixels - dp(activity, 24), dp(activity, 460));
        int maxHeight = Math.round(dm.heightPixels * 0.80f);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedBox(surface, border, dp(activity, 22), dp(activity, 1)));

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(activity, 20), dp(activity, 14), dp(activity, 14), dp(activity, 10));

        TextView title = new TextView(activity);
        title.setText(titleText);
        title.setTextColor(textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = buildPill(activity, "Đóng", textPrimary, subtleBg, 12, 6);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        header.addView(closeBtn);
        root.addView(header);

        final EditText search = new EditText(activity);
        search.setHint("Tìm kiếm...");
        search.setTextColor(textPrimary);
        search.setHintTextColor(textSecondary);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        search.setSingleLine(true);
        search.setBackground(roundedBox(card, border, dp(activity, 12), dp(activity, 1)));
        search.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.leftMargin = dp(activity, 16);
        sLp.rightMargin = dp(activity, 16);
        sLp.bottomMargin = dp(activity, 10);
        root.addView(search, sLp);

        ScrollView scroll = new ScrollView(activity);
        final LinearLayout listHost = new LinearLayout(activity);
        listHost.setOrientation(LinearLayout.VERTICAL);
        listHost.setPadding(dp(activity, 16), dp(activity, 4), dp(activity, 16), dp(activity, 16));
        scroll.addView(listHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] refreshRef = new Runnable[1];
        refreshRef[0] = new Runnable() {
            @Override
            public void run() {
                listHost.removeAllViews();
                provider.populate(listHost, search.getText().toString().trim(), refreshRef[0]);
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                refreshRef[0].run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        refreshRef[0].run();

        dialog.setContentView(root, new ViewGroup.LayoutParams(dialogWidth, maxHeight));
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) w.setLayout(dialogWidth, maxHeight);
    }

    private static void addDeletableDetailRow(
            Activity activity,
            LinearLayout host,
            String mainText,
            String subText,
            final Runnable onDelete) {
        boolean dark = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int card = dark ? 0xFF28282E : 0xFFFFFFFF;
        int border = dark ? 0xFF3A3A44 : 0xFFE2E6EE;
        int textPrimary = dark ? 0xFFF2F2F7 : 0xFF1A1C1E;
        int textSecondary = dark ? 0xFFAEAEB6 : 0xFF5F6368;
        int danger = dark ? 0xFFFF6B6B : 0xFFD93025;
        int subtleBg = dark ? 0xFF32323A : 0xFFE8EDF5;

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundedBox(card, border, dp(activity, 12), dp(activity, 1)));
        row.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 10), dp(activity, 10));

        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(activity);
        t1.setText(mainText);
        t1.setTextColor(textPrimary);
        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t1);

        TextView t2 = new TextView(activity);
        t2.setText(subText);
        t2.setTextColor(textSecondary);
        t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        col.addView(t2);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView del = buildPill(activity, "Xoá", danger, subtleBg, 12, 6);
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onDelete.run();
            }
        });
        row.addView(del);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(activity, 8);
        host.addView(row, lp);
    }

    private static void addEmptyHint(Activity activity, LinearLayout host, String text) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextColor(0xFF7A7F88);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setPadding(dp(activity, 8), dp(activity, 16), dp(activity, 8), dp(activity, 16));
        host.addView(tv);
    }

    private static void addSectionTitle(Activity activity, LinearLayout host, String text, int color) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(activity, 6), dp(activity, 12), dp(activity, 6), dp(activity, 6));
        host.addView(tv);
    }

    private static LinearLayout createCard(Activity activity, int cardColor, int borderColor) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedBox(cardColor, borderColor, dp(activity, 16), dp(activity, 1)));
        card.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private static void addStatRow(
            Activity activity,
            LinearLayout card,
            String label,
            String value,
            int labelColor,
            int valueColor,
            final Runnable onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));

        TextView l = new TextView(activity);
        l.setText(label);
        l.setTextColor(labelColor);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(activity);
        v.setText(onClick != null ? value + "  ›" : value);
        v.setTextColor(valueColor);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(v);

        if (onClick != null) {
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    onClick.run();
                }
            });
        }
        card.addView(row);
    }

    private static Dialog createCleanDialog(Activity activity) {
        Dialog d = new Dialog(activity);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(true);
        Window w = d.getWindow();
        if (w != null) w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        return d;
    }

    private static TextView buildPill(Activity activity, String text, int textColor, int bgColor, int ph, int pv) {
        TextView btn = new TextView(activity);
        btn.setText(text);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setPadding(dp(activity, ph), dp(activity, pv), dp(activity, ph), dp(activity, pv));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(activity, 18));
        btn.setBackground(bg);
        return btn;
    }

    private static GradientDrawable roundedBox(int fill, int stroke, int radiusPx, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) d.setStroke(strokePx, stroke);
        return d;
    }

    private static View divider(Activity activity, int color) {
        View v = new View(activity);
        v.setBackgroundColor(color);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(activity, 1))));
        return v;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics()));
    }
}
