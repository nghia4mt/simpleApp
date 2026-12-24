package app.morphe.extension.gboard.settings;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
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
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import app.morphe.extension.gboard.habits.HabitLearner;

/**
 * Local Habit Data overview & detail browser (Vietnamese/English vocabulary, learned typo
 * corrections, N-gram context pairs, sentence density, search & single-item delete, export/import, reset).
 * Layout inspired by GBrams "Habit data".
 */
public final class GboardHabitsUi {
    private static final String EXPORT_FILE_NAME = "simpleApp-gboard-habits.json";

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
        title.setText("Habit data");
        title.setTextColor(textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = buildPill(activity, "Close", textPrimary, subtleBg, 12, 6);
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
                addSectionTitle(activity, body, "PERSONAL LEARNING OVERVIEW (TAP TO VIEW DETAILS)", textSecondary);
                LinearLayout c1 = createCard(activity, card, border);
                addStatRow(activity, c1, "Vietnamese vocabulary", s.viWords + " words", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showWordListDialog(activity, "Vietnamese vocabulary", Boolean.TRUE, renderRef[0]);
                    }
                });
                c1.addView(divider(activity, border));
                addStatRow(activity, c1, "English / unaccented vocabulary", s.enWords + " words", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showWordListDialog(activity, "English / unaccented vocabulary", Boolean.FALSE, renderRef[0]);
                    }
                });
                c1.addView(divider(activity, border));
                addStatRow(activity, c1, "Learned auto-correction pairs", s.correctionCount + " pairs", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showCorrectionListDialog(activity, renderRef[0]);
                    }
                });
                c1.addView(divider(activity, border));
                addStatRow(activity, c1, "Context phrases (N-gram)", s.ngramCount + " phrases", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showNgramListDialog(activity, renderRef[0]);
                    }
                });
                c1.addView(divider(activity, border));
                addStatRow(activity, c1, "Sentences analyzed", s.sentencesAnalyzed + " sentences", textPrimary, accent, null);
                body.addView(c1);

                TextView note = new TextView(activity);
                note.setText("Tap any item to view details, search, or delete individual entries. All data is stored locally on device; new words wait 25 seconds before being saved to avoid learning typos.");
                note.setTextColor(textSecondary);
                note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                note.setPadding(dp(activity, 4), dp(activity, 8), dp(activity, 4), dp(activity, 10));
                body.addView(note);

                // Section 2: Vocabulary Breakdown
                addSectionTitle(activity, body, "LEARNED VOCABULARY", textSecondary);
                LinearLayout c2 = createCard(activity, card, border);
                addStatRow(activity, c2, "Total stored vocabulary", s.totalWords + " words", textPrimary, accent, new Runnable() {
                    @Override
                    public void run() {
                        showWordListDialog(activity, "All learned vocabulary", null, renderRef[0]);
                    }
                });
                c2.addView(divider(activity, border));
                addStatRow(activity, c2, "Accented Vietnamese words", s.accentedViWords + " words", textPrimary, accent, null);
                c2.addView(divider(activity, border));
                addStatRow(activity, c2, "Unaccented & foreign words", s.unaccentedWords + " words", textPrimary, accent, null);
                c2.addView(divider(activity, border));
                addStatRow(activity, c2, "Frequently typed words (≥ 3 times)", s.frequentWords + " words", textPrimary, accent, null);
                body.addView(c2);

                // Section 3: Context & N-gram
                addSectionTitle(activity, body, "PHRASES & NEXT-WORD CONTEXT", textSecondary);
                LinearLayout c3 = createCard(activity, card, border);
                addStatRow(activity, c3, "Next-word links (N-gram)", s.ngramCount + " phrases", textPrimary, accent, null);
                c3.addView(divider(activity, border));
                addStatRow(activity, c3, "Sentence-opening patterns", s.bosCount + " patterns", textPrimary, accent, null);
                c3.addView(divider(activity, border));
                addStatRow(activity, c3, "Frequent context pairs (≥ 2 times)", s.highFreqNgramCount + " phrases", textPrimary, accent, null);
                c3.addView(divider(activity, border));
                addStatRow(activity, c3, "Average learning density",
                        String.format(Locale.US, "%.1f phrases/sentence", s.avgDensity), textPrimary, accent, null);
                body.addView(c3);

                // Section 4: Data Management
                addSectionTitle(activity, body, "DATA MANAGEMENT", textSecondary);
                LinearLayout c4 = createCard(activity, card, border);

                // Export row
                addActionRow(
                        activity,
                        c4,
                        "Export learned data",
                        "Save to Downloads (.json) or copy JSON",
                        "Export",
                        textPrimary,
                        textSecondary,
                        accent,
                        subtleBg,
                        new Runnable() {
                            @Override
                            public void run() {
                                showExportDialog(activity);
                            }
                        });
                c4.addView(divider(activity, border));

                // Import row
                addActionRow(
                        activity,
                        c4,
                        "Import learned data",
                        "Restore from Downloads (.json) or paste JSON",
                        "Import",
                        textPrimary,
                        textSecondary,
                        accent,
                        subtleBg,
                        new Runnable() {
                            @Override
                            public void run() {
                                showImportDialog(activity, renderRef[0]);
                            }
                        });
                c4.addView(divider(activity, border));

                // Reset row
                addActionRow(
                        activity,
                        c4,
                        "Clear learned habit data",
                        "Reset all vocabulary, N-grams, and auto-correction pairs to 0",
                        "Reset",
                        danger,
                        textSecondary,
                        danger,
                        subtleBg,
                        new Runnable() {
                            @Override
                            public void run() {
                                HabitLearner.clearAll(activity);
                                renderRef[0].run();
                                Toast.makeText(activity, "All habit data has been reset to 0", Toast.LENGTH_SHORT).show();
                            }
                        });
                body.addView(c4);
            }
        };
        renderRef[0].run();

        dialog.setContentView(root, new ViewGroup.LayoutParams(dialogWidth, maxHeight));
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) w.setLayout(dialogWidth, maxHeight);
    }

    private static void addActionRow(
            Activity activity,
            LinearLayout card,
            String titleText,
            String subText,
            String buttonLabel,
            int titleColor,
            int subColor,
            int btnTextColor,
            int btnBgColor,
            final Runnable onClick) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView tTitle = new TextView(activity);
        tTitle.setText(titleText);
        tTitle.setTextColor(titleColor);
        tTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tTitle.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(tTitle);

        TextView tSub = new TextView(activity);
        tSub.setText(subText);
        tSub.setTextColor(subColor);
        tSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        texts.addView(tSub);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btn = buildPill(activity, buttonLabel, btnTextColor, btnBgColor, 14, 8);
        View.OnClickListener clickListener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClick.run();
            }
        };
        btn.setOnClickListener(clickListener);
        row.setOnClickListener(clickListener);
        row.addView(btn);
        card.addView(row);
    }

    private static void showExportDialog(final Activity activity) {
        final boolean dark = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        final int surface = dark ? 0xFF1C1C20 : 0xFFF2F3F7;
        final int card = dark ? 0xFF28282E : 0xFFFFFFFF;
        final int border = dark ? 0xFF3A3A44 : 0xFFE2E6EE;
        final int textPrimary = dark ? 0xFFF2F2F7 : 0xFF1A1C1E;
        final int textSecondary = dark ? 0xFFAEAEB6 : 0xFF5F6368;
        final int accent = dark ? 0xFF4C8DF6 : 0xFF1A73E8;
        final int subtleBg = dark ? 0xFF32323A : 0xFFE8EDF5;

        final HabitLearner.StatsSummary s = HabitLearner.getStats(activity);
        final String json = HabitLearner.exportToJson(activity);
        final int byteLen = json.getBytes(StandardCharsets.UTF_8).length;

        final Dialog dialog = createCleanDialog(activity);
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int dialogWidth = Math.min(dm.widthPixels - dp(activity, 24), dp(activity, 460));
        int maxHeight = Math.round(dm.heightPixels * 0.78f);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedBox(surface, border, dp(activity, 22), dp(activity, 1)));

        // Header
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(activity, 20), dp(activity, 14), dp(activity, 14), dp(activity, 10));

        TextView title = new TextView(activity);
        title.setText("Export learned data");
        title.setTextColor(textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = buildPill(activity, "Close", textPrimary, subtleBg, 12, 6);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        header.addView(closeBtn);
        root.addView(header);
        root.addView(divider(activity, border));

        // Body
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 12));

        TextView summary = new TextView(activity);
        summary.setText(String.format(
                Locale.US,
                "Ready to export %d words, %d N-gram phrases, %d auto-correction pairs (%d sentences) — %.1f KB.\nDefault file: Downloads/%s",
                s.totalWords, s.ngramCount, s.correctionCount, s.sentencesAnalyzed,
                byteLen / 1024f, EXPORT_FILE_NAME));
        summary.setTextColor(textSecondary);
        summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        summary.setPadding(dp(activity, 2), 0, dp(activity, 2), dp(activity, 10));
        body.addView(summary);

        TextView preview = new TextView(activity);
        String previewText = json.length() > 3000 ? json.substring(0, 3000) + "\n... (preview truncated)" : json;
        preview.setText(previewText);
        preview.setTextColor(textPrimary);
        preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        preview.setTypeface(Typeface.MONOSPACE);
        preview.setTextIsSelectable(true);
        preview.setBackground(roundedBox(card, border, dp(activity, 12), dp(activity, 1)));
        preview.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        body.addView(preview);

        scroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Fixed footer
        root.addView(divider(activity, border));
        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(activity, 16), dp(activity, 10), dp(activity, 16), dp(activity, 12));

        TextView copyBtn = buildPill(activity, "Copy JSON", textPrimary, subtleBg, 14, 9);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("simpleApp Gboard Habits", json));
                    Toast.makeText(activity, "JSON copied to clipboard", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(activity, "Could not access clipboard", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.rightMargin = dp(activity, 10);
        footer.addView(copyBtn, cLp);

        TextView saveBtn = buildPill(activity, "Save to Downloads", Color.WHITE, accent, 14, 9);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String savedPath = saveExportToDownloads(activity, json);
                if (savedPath != null) {
                    Toast.makeText(activity, "Saved: " + savedPath, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(activity, "Could not save file; please use Copy JSON instead", Toast.LENGTH_LONG).show();
                }
            }
        });
        footer.addView(saveBtn);
        root.addView(footer);

        dialog.setContentView(root, new ViewGroup.LayoutParams(dialogWidth, maxHeight));
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) w.setLayout(dialogWidth, maxHeight);
    }

    private static void showImportDialog(final Activity activity, final Runnable onChanged) {
        final boolean dark = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        final int surface = dark ? 0xFF1C1C20 : 0xFFF2F3F7;
        final int card = dark ? 0xFF28282E : 0xFFFFFFFF;
        final int border = dark ? 0xFF3A3A44 : 0xFFE2E6EE;
        final int textPrimary = dark ? 0xFFF2F2F7 : 0xFF1A1C1E;
        final int textSecondary = dark ? 0xFFAEAEB6 : 0xFF5F6368;
        final int accent = dark ? 0xFF4C8DF6 : 0xFF1A73E8;
        final int subtleBg = dark ? 0xFF32323A : 0xFFE8EDF5;

        final Dialog dialog = createCleanDialog(activity);
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int dialogWidth = Math.min(dm.widthPixels - dp(activity, 24), dp(activity, 460));
        int maxHeight = Math.round(dm.heightPixels * 0.82f);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedBox(surface, border, dp(activity, 22), dp(activity, 1)));

        // Header
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(activity, 20), dp(activity, 14), dp(activity, 14), dp(activity, 10));

        TextView title = new TextView(activity);
        title.setText("Import learned data");
        title.setTextColor(textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = buildPill(activity, "Close", textPrimary, subtleBg, 12, 6);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        header.addView(closeBtn);
        root.addView(header);
        root.addView(divider(activity, border));

        // Body
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 12));

        final EditText jsonInput = new EditText(activity);
        jsonInput.setHint("Paste exported JSON content or tap \"Load from Downloads\"...");
        jsonInput.setTextColor(textPrimary);
        jsonInput.setHintTextColor(textSecondary);
        jsonInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        jsonInput.setTypeface(Typeface.MONOSPACE);
        jsonInput.setGravity(Gravity.TOP | Gravity.START);
        jsonInput.setMinLines(5);
        jsonInput.setMaxLines(9);
        jsonInput.setBackground(roundedBox(card, border, dp(activity, 12), dp(activity, 1)));
        jsonInput.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));

        // Quick-load buttons row
        LinearLayout quickRow = new LinearLayout(activity);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        quickRow.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qLp.bottomMargin = dp(activity, 10);

        TextView loadFileBtn = buildPill(activity, "Load from Downloads", accent, subtleBg, 12, 7);
        loadFileBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String loaded = readExportFromDownloads(activity);
                if (loaded != null && !loaded.trim().isEmpty()) {
                    jsonInput.setText(loaded);
                    Toast.makeText(activity, "Loaded file " + EXPORT_FILE_NAME, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(activity, "Could not find " + EXPORT_FILE_NAME + " in Downloads", Toast.LENGTH_LONG).show();
                }
            }
        });
        LinearLayout.LayoutParams lfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lfLp.rightMargin = dp(activity, 8);
        quickRow.addView(loadFileBtn, lfLp);

        TextView pasteBtn = buildPill(activity, "Paste clipboard", textPrimary, subtleBg, 12, 7);
        pasteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                        && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence clipText = cm.getPrimaryClip().getItemAt(0).coerceToText(activity);
                    if (clipText != null && clipText.length() > 0) {
                        jsonInput.setText(clipText.toString());
                        Toast.makeText(activity, "Pasted from clipboard", Toast.LENGTH_SHORT).show();
                        return;
                    }
                }
                Toast.makeText(activity, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            }
        });
        quickRow.addView(pasteBtn);
        body.addView(quickRow, qLp);
        body.addView(jsonInput);

        // Merge toggle card
        LinearLayout mergeCard = createCard(activity, card, border);
        LinearLayout.LayoutParams mcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mcLp.topMargin = dp(activity, 12);

        LinearLayout mergeRow = new LinearLayout(activity);
        mergeRow.setOrientation(LinearLayout.HORIZONTAL);
        mergeRow.setGravity(Gravity.CENTER_VERTICAL);
        mergeRow.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10));

        LinearLayout mergeTexts = new LinearLayout(activity);
        mergeTexts.setOrientation(LinearLayout.VERTICAL);
        TextView mTitle = new TextView(activity);
        mTitle.setText("Merge with existing data");
        mTitle.setTextColor(textPrimary);
        mTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        mTitle.setTypeface(Typeface.DEFAULT_BOLD);
        mergeTexts.addView(mTitle);

        TextView mSub = new TextView(activity);
        mSub.setText("Enable to merge; disable to replace all existing data");
        mSub.setTextColor(textSecondary);
        mSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        mergeTexts.addView(mSub);
        mergeRow.addView(mergeTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch mergeSwitch = new Switch(activity);
        mergeSwitch.setChecked(true);
        mergeRow.addView(mergeSwitch);
        mergeCard.addView(mergeRow);
        body.addView(mergeCard, mcLp);

        scroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Fixed footer
        root.addView(divider(activity, border));
        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(activity, 16), dp(activity, 10), dp(activity, 16), dp(activity, 12));

        TextView cancelBtn = buildPill(activity, "Cancel", textPrimary, subtleBg, 14, 9);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        LinearLayout.LayoutParams cnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cnLp.rightMargin = dp(activity, 10);
        footer.addView(cancelBtn, cnLp);

        TextView importBtn = buildPill(activity, "Import data", Color.WHITE, accent, 14, 9);
        importBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String raw = jsonInput.getText().toString();
                HabitLearner.ImportResult res = HabitLearner.importFromJson(
                        activity, raw, mergeSwitch.isChecked());
                if (res == null) {
                    Toast.makeText(activity,
                            "Invalid JSON data or unsupported simpleApp format",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                if (onChanged != null) onChanged.run();
                dialog.dismiss();
                Toast.makeText(
                        activity,
                        String.format(
                                Locale.US,
                                "Imported %d words, %d N-gram phrases, %d auto-correction pairs",
                                res.wordsImported, res.ngramsImported, res.correctionsImported),
                        Toast.LENGTH_LONG).show();
            }
        });
        footer.addView(importBtn);
        root.addView(footer);

        dialog.setContentView(root, new ViewGroup.LayoutParams(dialogWidth, maxHeight));
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) w.setLayout(dialogWidth, maxHeight);
    }

    private static String saveExportToDownloads(Activity activity, String json) {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ContentResolver resolver = activity.getContentResolver();
                Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                Uri targetUri = findExistingDownloadUri(resolver, collection, EXPORT_FILE_NAME);
                if (targetUri != null) {
                    try (OutputStream out = resolver.openOutputStream(targetUri, "wt")) {
                        if (out != null) {
                            out.write(bytes);
                            return "Downloads/" + EXPORT_FILE_NAME;
                        }
                    } catch (Throwable ignored) {
                        // Fall through to inserting a new entry if existing URI is not writable
                    }
                }
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, EXPORT_FILE_NAME);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri inserted = resolver.insert(collection, cv);
                if (inserted != null) {
                    try (OutputStream out = resolver.openOutputStream(inserted, "w")) {
                        if (out != null) {
                            out.write(bytes);
                            return "Downloads/" + EXPORT_FILE_NAME;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        try {
            File dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) dir = activity.getFilesDir();
            if (dir != null) {
                File f = new File(dir, EXPORT_FILE_NAME);
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(bytes);
                    return f.getAbsolutePath();
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String readExportFromDownloads(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ContentResolver resolver = activity.getContentResolver();
                Uri uri = findExistingDownloadUri(
                        resolver, MediaStore.Downloads.EXTERNAL_CONTENT_URI, EXPORT_FILE_NAME);
                if (uri != null) {
                    try (InputStream in = resolver.openInputStream(uri)) {
                        if (in != null) return readStreamUtf8(in);
                    }
                }
            } catch (Throwable ignored) {}
        }
        try {
            File dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) dir = activity.getFilesDir();
            if (dir != null) {
                File f = new File(dir, EXPORT_FILE_NAME);
                if (f.exists() && f.length() > 0) {
                    try (FileInputStream in = new FileInputStream(f)) {
                        return readStreamUtf8(in);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Uri findExistingDownloadUri(ContentResolver resolver, Uri collection, String displayName) {
        String[] projection = new String[] { MediaStore.MediaColumns._ID };
        String selection = MediaStore.MediaColumns.DISPLAY_NAME + "=?";
        String[] args = new String[] { displayName };
        try (Cursor c = resolver.query(
                collection, projection, selection, args,
                MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
            if (c != null && c.moveToFirst()) {
                long id = c.getLong(0);
                return ContentUris.withAppendedId(collection, id);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String readStreamUtf8(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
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
                    addDeletableDetailRow(activity, container, item.word, item.count + "x", new Runnable() {
                        @Override
                        public void run() {
                            HabitLearner.deleteWord(activity, item.word);
                            refresh.run();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                    if (++shown >= 200) break;
                }
                if (shown == 0) addEmptyHint(activity, container, "No matching entries.");
            }
        });
    }

    private static void showNgramListDialog(final Activity activity, final Runnable onChanged) {
        showSearchableListDialog(activity, "Context phrases (N-gram)", new ListProvider() {
            @Override
            public void populate(LinearLayout container, String query, final Runnable refresh) {
                List<HabitLearner.NgramStat> items = HabitLearner.listNgrams(activity);
                String q = query.toLowerCase(Locale.ROOT);
                int shown = 0;
                for (final HabitLearner.NgramStat item : items) {
                    if (!q.isEmpty() && !item.pair.toLowerCase(Locale.ROOT).contains(q)) continue;
                    addDeletableDetailRow(activity, container, item.pair, item.count + "x", new Runnable() {
                        @Override
                        public void run() {
                            HabitLearner.deleteNgram(activity, item.pair);
                            refresh.run();
                            if (onChanged != null) onChanged.run();
                        }
                    });
                    if (++shown >= 200) break;
                }
                if (shown == 0) addEmptyHint(activity, container, "No context phrases yet.");
            }
        });
    }

    private static void showCorrectionListDialog(final Activity activity, final Runnable onChanged) {
        showSearchableListDialog(activity, "Learned auto-correction pairs", new ListProvider() {
            @Override
            public void populate(LinearLayout container, String query, final Runnable refresh) {
                List<HabitLearner.CorrectionRule> items = HabitLearner.listCorrections(activity);
                String q = query.toLowerCase(Locale.ROOT);
                int shown = 0;
                for (final HabitLearner.CorrectionRule item : items) {
                    String label = item.typo + " → " + item.correction;
                    if (!q.isEmpty() && !label.toLowerCase(Locale.ROOT).contains(q)) continue;
                    addDeletableDetailRow(activity, container, label, "Auto-fix", new Runnable() {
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
                            "No auto-correction pairs yet. When you delete a mistyped word and retype the correct one, the rule is saved here automatically.");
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

        TextView closeBtn = buildPill(activity, "Close", textPrimary, subtleBg, 12, 6);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        header.addView(closeBtn);
        root.addView(header);

        final EditText search = new EditText(activity);
        search.setHint("Search...");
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

        TextView del = buildPill(activity, "Delete", danger, subtleBg, 12, 6);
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
