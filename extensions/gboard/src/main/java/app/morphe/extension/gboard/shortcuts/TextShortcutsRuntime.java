package app.morphe.extension.gboard.shortcuts;

import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.Locale;

import app.morphe.extension.gboard.habits.HabitLearner;
import app.morphe.extension.gboard.settings.GboardSettings;

/**
 * Runtime engine for Vietnamese/general text shortcuts (e.g. "ko" -> "không")
 * and local typing habit learning (vocabulary, N-grams, delete-retype auto-corrections).
 * Adapted from GBrams / GboardPatches.
 */
public final class TextShortcutsRuntime {
    private static final long UNDO_WINDOW_MS = 6_000L;
    /** Matches android.inputmethodservice.Keyboard.KEYCODE_DELETE (-5). */
    private static final int KEYCODE_DELETE = -5;

    private static volatile WeakReference<InputMethodService> activeServiceRef = new WeakReference<>(null);
    private static volatile boolean passwordFieldActive;

    private static volatile String lastExpandedText;
    private static volatile String lastOriginalShortcut;
    private static volatile long lastExpansionTimeMs;
    private static volatile boolean lastExpansionWasLearnedCorrection;
    private static volatile String suppressedTokenAfterUndo;
    private static volatile String lastCommittedToken;

    private TextShortcutsRuntime() {}

    public static void onServiceCreated(@Nullable InputMethodService service) {
        if (service != null) {
            activeServiceRef = new WeakReference<>(service);
            HabitLearner.ensureLoaded(service);
            GboardSettings.purgeLegacyPreferences(service);
        }
    }

    public static void onStartInputView(@Nullable InputMethodService service, @Nullable EditorInfo editorInfo) {
        if (service != null) {
            activeServiceRef = new WeakReference<>(service);
            HabitLearner.onSessionBoundary(service);
        }
        passwordFieldActive = isPasswordEditor(editorInfo);
        lastCommittedToken = null;
        suppressedTokenAfterUndo = null;
        clearUndoState();
    }

    public static boolean maybeHandleKeyEvent(int keyCode, @Nullable Object keyData) {
        try {
            InputMethodService service = activeServiceRef.get();
            if (service == null || passwordFieldActive) {
                return false;
            }
            GboardSettings.Snapshot snapshot = GboardSettings.getSnapshot(service);
            boolean habitEnabled = GboardSettings.isHabitLearningEnabled(service);

            if (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KEYCODE_DELETE) {
                InputConnection ic = service.getCurrentInputConnection();
                if (ic != null) {
                    if (maybeUndoLastExpansion(service, ic)) {
                        return true;
                    }
                    if (habitEnabled) {
                        CharSequence before = ic.getTextBeforeCursor(36, 0);
                        String trailing = extractTrailingToken(before);
                        if (trailing != null && trailing.length() >= 2) {
                            HabitLearner.onWordDeleted(trailing);
                        } else if (lastCommittedToken != null) {
                            HabitLearner.onWordDeleted(lastCommittedToken);
                            lastCommittedToken = null;
                        }
                    }
                }
                suppressedTokenAfterUndo = null;
                clearUndoState();
                return false;
            }

            String trigger = resolveTriggerText(keyCode, keyData);
            if (trigger != null) {
                InputConnection ic = service.getCurrentInputConnection();
                if (ic != null) {
                    int fetchLen = Math.max(snapshot.maxShortcutLength + 2, 36);
                    CharSequence before = ic.getTextBeforeCursor(fetchLen, 0);
                    String token = extractTrailingToken(before);

                    // If user just undid an expansion back to this exact token (e.g. em -> làm -> Backspace -> em -> Space),
                    // keep the original token untouched and consume the suppression.
                    if (token != null && shouldSuppressAfterUndo(token)) {
                        suppressedTokenAfterUndo = null;
                        clearUndoState();
                        if (habitEnabled) {
                            HabitLearner.recordCommittedWord(service, token, trigger, true);
                        }
                        lastCommittedToken = token;
                        return false;
                    }
                    suppressedTokenAfterUndo = null;

                    // 1. Text shortcuts take top priority when enabled.
                    if (snapshot.enabled && snapshot.autoExpand && !snapshot.exactMap.isEmpty() && token != null) {
                        String phrase = lookupPhrase(snapshot, token);
                        if (phrase != null) {
                            replaceBeforeCursor(ic, token, phrase, trigger, false);
                            if (habitEnabled) {
                                HabitLearner.recordCommittedWord(service, phrase, trigger, true);
                            }
                            lastCommittedToken = phrase;
                            return true;
                        }
                    }

                    // 2. Learned delete-retype auto-correction (e.g. "khogn" -> "không").
                    if (habitEnabled && token != null) {
                        String learned = HabitLearner.lookupLearnedCorrection(service, token);
                        if (learned != null) {
                            replaceBeforeCursor(ic, token, learned, trigger, true);
                            HabitLearner.recordCommittedWord(service, learned, trigger, true);
                            lastCommittedToken = learned;
                            return true;
                        }

                        // 3. Habit vocabulary auto-match (unaccented -> accented or 1-char typo).
                        String habitWord = HabitLearner.lookupHabitWord(service, token, lastCommittedToken);
                        if (habitWord != null) {
                            replaceBeforeCursor(ic, token, habitWord, trigger, true);
                            HabitLearner.recordCommittedWord(service, habitWord, trigger, true);
                            lastCommittedToken = habitWord;
                            return true;
                        }

                        HabitLearner.recordCommittedWord(service, token, trigger, true);
                        lastCommittedToken = token;
                    }
                }
            }

            if (shouldClearUndoStateOnEvent(keyCode, keyData)) {
                suppressedTokenAfterUndo = null;
                clearUndoState();
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Returns whether an unhandled key event should clear the pending undo / post-undo suppression
     * state. Gboard dispatches internal negative-keyCode events (e.g. -10188 / -0x27cc) and
     * modifier events immediately after commitText(); those must not wipe undo state.
     */
    public static boolean shouldClearUndoStateOnEvent(int keyCode, @Nullable Object keyData) {
        if (keyCode < 0) {
            return false;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT:
            case KeyEvent.KEYCODE_ALT_LEFT:
            case KeyEvent.KEYCODE_ALT_RIGHT:
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_CTRL_RIGHT:
            case KeyEvent.KEYCODE_META_LEFT:
            case KeyEvent.KEYCODE_META_RIGHT:
            case KeyEvent.KEYCODE_CAPS_LOCK:
            case KeyEvent.KEYCODE_SYM:
            case KeyEvent.KEYCODE_FUNCTION:
                return false;
            default:
                break;
        }
        if (keyData instanceof CharSequence) {
            CharSequence cs = (CharSequence) keyData;
            for (int i = 0; i < cs.length(); i++) {
                if (!Character.isISOControl(cs.charAt(i))) {
                    return true;
                }
            }
        }
        return keyCode > KeyEvent.KEYCODE_UNKNOWN;
    }

    /** Pure helper exposed for unit testing the undo -> space suppression flow. */
    public static boolean shouldSuppressAfterUndo(@Nullable String token) {
        String suppressed = suppressedTokenAfterUndo;
        return suppressed != null && token != null && suppressed.equalsIgnoreCase(token);
    }

    /** Package/test helper to mark a token as just undone. */
    public static void markUndoneToken(@Nullable String originalToken) {
        suppressedTokenAfterUndo = originalToken;
    }

    private static void replaceBeforeCursor(
            InputConnection ic,
            String originalToken,
            String replacement,
            String trigger,
            boolean fromLearnedCorrection) {
        String expanded = replacement + trigger;
        ic.beginBatchEdit();
        try {
            ic.finishComposingText();
            ic.deleteSurroundingText(originalToken.length(), 0);
            ic.commitText(expanded, 1);
        } finally {
            ic.endBatchEdit();
        }
        lastExpandedText = expanded;
        lastOriginalShortcut = originalToken;
        lastExpansionTimeMs = SystemClock.uptimeMillis();
        lastExpansionWasLearnedCorrection = fromLearnedCorrection;
    }

    @Nullable
    private static String resolveTriggerText(int keyCode, @Nullable Object keyData) {
        if (keyCode == KeyEvent.KEYCODE_SPACE) {
            return " ";
        }
        if (keyCode == KeyEvent.KEYCODE_ENTER) {
            return "\n";
        }
        if (keyData instanceof CharSequence) {
            String text = keyData.toString();
            if (text.length() == 1) {
                char c = text.charAt(0);
                if (c == ' ' || c == '\n' || c == '.' || c == ',' || c == '?' || c == '!'
                        || c == ':' || c == ';' || c == ')' || c == ']' || c == '"' || c == '\'') {
                    return text;
                }
            }
        }
        return null;
    }

    @Nullable
    private static String lookupPhrase(GboardSettings.Snapshot snapshot, String token) {
        String exact = snapshot.exactMap.get(token);
        if (exact != null) {
            return exact;
        }
        String lower = token.toLowerCase(Locale.ROOT);
        String base = snapshot.lowerMap.get(lower);
        if (base == null) {
            return null;
        }
        if (token.equals(token.toUpperCase(Locale.ROOT)) && !token.equals(lower)) {
            return base.toUpperCase(Locale.ROOT);
        }
        if (token.length() > 0 && Character.isUpperCase(token.charAt(0)) && base.length() > 0) {
            return Character.toUpperCase(base.charAt(0)) + base.substring(1);
        }
        return base;
    }

    private static boolean maybeUndoLastExpansion(InputMethodService service, InputConnection ic) {
        String expanded = lastExpandedText;
        String original = lastOriginalShortcut;
        long timeMs = lastExpansionTimeMs;
        boolean wasLearned = lastExpansionWasLearnedCorrection;
        clearUndoState();

        if (expanded == null || original == null) {
            return false;
        }
        if (SystemClock.uptimeMillis() - timeMs > UNDO_WINDOW_MS) {
            return false;
        }
        CharSequence before = ic.getTextBeforeCursor(expanded.length(), 0);
        if (before == null || !expanded.equals(before.toString())) {
            return false;
        }
        ic.beginBatchEdit();
        try {
            ic.finishComposingText();
            ic.deleteSurroundingText(expanded.length(), 0);
            ic.commitText(original, 1);
        } finally {
            ic.endBatchEdit();
        }
        suppressedTokenAfterUndo = original;
        if (wasLearned) {
            HabitLearner.deleteCorrection(service, original);
        }
        return true;
    }

    @Nullable
    static String extractTrailingToken(@Nullable CharSequence text) {
        if (text == null || text.length() == 0) {
            return null;
        }
        int end = text.length();
        int start = end;
        while (start > 0) {
            char c = text.charAt(start - 1);
            if (Character.isWhitespace(c)) {
                break;
            }
            if (start == end && isTrailingDelimiter(c)) {
                return null;
            }
            if (isTokenBoundary(c)) {
                break;
            }
            start--;
        }
        if (start >= end) {
            return null;
        }
        return text.subSequence(start, end).toString();
    }

    private static boolean isTrailingDelimiter(char c) {
        return c == ',' || c == '.' || c == ';' || c == ':' || c == '!' || c == '?' || c == ')' || c == ']';
    }

    private static boolean isTokenBoundary(char c) {
        return c == '(' || c == '[' || c == '{' || c == '<' || c == '"' || c == '\'' || c == ',';
    }

    private static void clearUndoState() {
        lastExpandedText = null;
        lastOriginalShortcut = null;
        lastExpansionTimeMs = 0L;
        lastExpansionWasLearnedCorrection = false;
    }

    private static boolean isPasswordEditor(@Nullable EditorInfo ei) {
        if (ei == null) return false;
        int cls = ei.inputType & InputType.TYPE_MASK_CLASS;
        int var = ei.inputType & InputType.TYPE_MASK_VARIATION;
        if (cls == InputType.TYPE_CLASS_TEXT) {
            return var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                    || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                    || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        }
        if (cls == InputType.TYPE_CLASS_NUMBER) {
            return var == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        }
        return false;
    }
}
