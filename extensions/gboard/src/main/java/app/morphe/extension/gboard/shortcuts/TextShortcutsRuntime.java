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

import app.morphe.extension.gboard.settings.GboardSettings;

/**
 * Runtime engine for Vietnamese/general text shortcuts (gõ tắt, e.g. "ko" -> "không").
 * Adapted from GBrams / GboardPatches text-shortcuts runtime.
 */
public final class TextShortcutsRuntime {
    private static final long UNDO_WINDOW_MS = 6_000L;

    private static volatile WeakReference<InputMethodService> activeServiceRef = new WeakReference<>(null);
    private static volatile boolean passwordFieldActive;

    private static volatile String lastExpandedText;
    private static volatile String lastOriginalShortcut;
    private static volatile long lastExpansionTimeMs;

    private TextShortcutsRuntime() {}

    public static void onServiceCreated(@Nullable InputMethodService service) {
        if (service != null) {
            activeServiceRef = new WeakReference<>(service);
        }
    }

    public static void onStartInputView(@Nullable InputMethodService service, @Nullable EditorInfo editorInfo) {
        if (service != null) {
            activeServiceRef = new WeakReference<>(service);
        }
        passwordFieldActive = isPasswordEditor(editorInfo);
        clearUndoState();
    }

    public static boolean maybeHandleKeyEvent(int keyCode, @Nullable Object keyData) {
        try {
            InputMethodService service = activeServiceRef.get();
            if (service == null || passwordFieldActive) {
                return false;
            }
            GboardSettings.Snapshot snapshot = GboardSettings.getSnapshot(service);
            if (!snapshot.enabled || snapshot.exactMap.isEmpty()) {
                return false;
            }

            if (keyCode == KeyEvent.KEYCODE_DEL) {
                if (snapshot.autoExpand) {
                    InputConnection ic = service.getCurrentInputConnection();
                    if (ic != null && maybeUndoLastExpansion(ic)) {
                        return true;
                    }
                }
                clearUndoState();
                return false;
            }

            if (snapshot.autoExpand) {
                String trigger = resolveTriggerText(keyCode, keyData);
                if (trigger != null) {
                    InputConnection ic = service.getCurrentInputConnection();
                    if (ic != null && tryExpandBeforeCursor(ic, snapshot, trigger)) {
                        return true;
                    }
                }
            }

            clearUndoState();
            return false;
        } catch (Throwable ignored) {
            return false;
        }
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

    private static boolean tryExpandBeforeCursor(
            InputConnection ic,
            GboardSettings.Snapshot snapshot,
            String trigger) {
        int fetchLen = Math.max(snapshot.maxShortcutLength + 2, 16);
        CharSequence before = ic.getTextBeforeCursor(fetchLen, 0);
        String token = extractTrailingToken(before);
        if (token == null || token.isEmpty()) {
            return false;
        }

        String phrase = lookupPhrase(snapshot, token);
        if (phrase == null) {
            return false;
        }

        String expanded = phrase + trigger;
        ic.beginBatchEdit();
        try {
            ic.finishComposingText();
            ic.deleteSurroundingText(token.length(), 0);
            ic.commitText(expanded, 1);
        } finally {
            ic.endBatchEdit();
        }

        lastExpandedText = expanded;
        lastOriginalShortcut = token;
        lastExpansionTimeMs = SystemClock.uptimeMillis();
        return true;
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

    private static boolean maybeUndoLastExpansion(InputConnection ic) {
        String expanded = lastExpandedText;
        String original = lastOriginalShortcut;
        long timeMs = lastExpansionTimeMs;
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
        return true;
    }

    @Nullable
    private static String extractTrailingToken(@Nullable CharSequence text) {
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
