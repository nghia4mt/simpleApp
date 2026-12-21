package app.morphe.extension.gboard.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent settings and text shortcut storage for Gboard patches.
 * Mirrors to device-protected storage on Android 7.0+ so shortcuts remain available
 * before first unlock on Direct Boot devices.
 */
public final class GboardSettings {
    private static volatile Context sAppContext;
    private static final String PREFS_NAME = "simpleapp_gboard_prefs";
    private static final String KEY_TRACKERS_DISABLED = "trackers_disabled";
    private static final String KEY_SHORTCUTS_ENABLED = "text_shortcuts_enabled";
    private static final String KEY_SHORTCUTS_AUTO_EXPAND = "text_shortcuts_auto_expand";
    private static final String KEY_SHORTCUTS_JSON = "text_shortcuts_json";
    private static final String KEY_DEFAULTS_SEEDED = "text_shortcuts_seeded_v1";
    private static final String KEY_HABIT_LEARNING_ENABLED = "habit_learning_enabled";
    private static final String KEY_CLIPBOARD_KEEP_ENABLED = "clipboard_keep_enabled";
    private static final String KEY_CLIPBOARD_MAX_COUNT = "clipboard_max_count";
    private static final String KEY_SWIPE_DOWN_HIDE_ENABLED = "swipe_down_hide_enabled";
    public static final int DEFAULT_CLIPBOARD_MAX_COUNT = 10;

    public static final class ShortcutEntry {
        public final String shortcut;
        public final String phrase;

        public ShortcutEntry(@NonNull String shortcut, @NonNull String phrase) {
            this.shortcut = shortcut;
            this.phrase = phrase;
        }
    }

    public static final class Snapshot {
        public final boolean enabled;
        public final boolean autoExpand;
        public final Map<String, String> exactMap;
        public final Map<String, String> lowerMap;
        public final int maxShortcutLength;

        Snapshot(boolean enabled, boolean autoExpand, Map<String, String> exactMap) {
            this.enabled = enabled;
            this.autoExpand = autoExpand;
            this.exactMap = Collections.unmodifiableMap(exactMap);
            LinkedHashMap<String, String> lower = new LinkedHashMap<>();
            int maxLen = 0;
            for (Map.Entry<String, String> e : exactMap.entrySet()) {
                String k = e.getKey();
                if (k.length() > maxLen) {
                    maxLen = k.length();
                }
                String lk = k.toLowerCase();
                if (!lower.containsKey(lk)) {
                    lower.put(lk, e.getValue());
                }
            }
            this.lowerMap = Collections.unmodifiableMap(lower);
            this.maxShortcutLength = maxLen;
        }
    }

    private static volatile Snapshot cachedSnapshot;

    private GboardSettings() {}

    @Nullable
    private static Context resolveContext(@Nullable Context ctx) {
        if (ctx != null) {
            Context app = ctx.getApplicationContext();
            Context resolved = app != null ? app : ctx;
            sAppContext = resolved;
            return resolved;
        }
        return sAppContext;
    }

    @Nullable
    private static SharedPreferences getPrefs(@Nullable Context ctx) {
        Context c = resolveContext(ctx);
        if (c == null) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                Context dp = c.createDeviceProtectedStorageContext();
                if (dp != null) {
                    return dp.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                }
            } catch (Throwable ignored) {}
        }
        return c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isTrackersDisabled() {
        return isTrackersDisabled(null);
    }

    public static boolean isTrackersDisabled(@Nullable Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        return sp == null || sp.getBoolean(KEY_TRACKERS_DISABLED, true);
    }

    public static void setTrackersDisabled(@Nullable Context ctx, boolean disabled) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp != null) {
            sp.edit().putBoolean(KEY_TRACKERS_DISABLED, disabled).apply();
        }
    }

    public static boolean isTextShortcutsEnabled(@Nullable Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        return sp == null || sp.getBoolean(KEY_SHORTCUTS_ENABLED, true);
    }

    public static void setTextShortcutsEnabled(@Nullable Context ctx, boolean enabled) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp != null) {
            sp.edit().putBoolean(KEY_SHORTCUTS_ENABLED, enabled).apply();
        }
        cachedSnapshot = null;
    }

    public static boolean isAutoExpandOnSpace(@Nullable Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        return sp == null || sp.getBoolean(KEY_SHORTCUTS_AUTO_EXPAND, true);
    }

    public static void setAutoExpandOnSpace(@Nullable Context ctx, boolean autoExpand) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp != null) {
            sp.edit().putBoolean(KEY_SHORTCUTS_AUTO_EXPAND, autoExpand).apply();
        }
        cachedSnapshot = null;
    }

    public static boolean isHabitLearningEnabled(@Nullable Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        return sp == null || sp.getBoolean(KEY_HABIT_LEARNING_ENABLED, true);
    }

    public static void setHabitLearningEnabled(@Nullable Context ctx, boolean enabled) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp != null) {
            sp.edit().putBoolean(KEY_HABIT_LEARNING_ENABLED, enabled).apply();
        }
    }

    public static boolean isClipboardKeepEnabled(@Nullable Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        return sp == null || sp.getBoolean(KEY_CLIPBOARD_KEEP_ENABLED, true);
    }

    public static void setClipboardKeepEnabled(@Nullable Context ctx, boolean enabled) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp != null) {
            sp.edit().putBoolean(KEY_CLIPBOARD_KEEP_ENABLED, enabled).apply();
        }
    }

    public static int getClipboardMaxCount(@Nullable Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        int raw = sp == null ? DEFAULT_CLIPBOARD_MAX_COUNT : sp.getInt(KEY_CLIPBOARD_MAX_COUNT, DEFAULT_CLIPBOARD_MAX_COUNT);
        return sanitizeClipboardMaxCount(raw);
    }

    public static void setClipboardMaxCount(@Nullable Context ctx, int count) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp != null) {
            sp.edit().putInt(KEY_CLIPBOARD_MAX_COUNT, sanitizeClipboardMaxCount(count)).apply();
        }
    }

    public static boolean isSwipeDownHideEnabled(@Nullable Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        return sp == null || sp.getBoolean(KEY_SWIPE_DOWN_HIDE_ENABLED, true);
    }

    public static void setSwipeDownHideEnabled(@Nullable Context ctx, boolean enabled) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp != null) {
            sp.edit().putBoolean(KEY_SWIPE_DOWN_HIDE_ENABLED, enabled).apply();
        }
    }

    public static int sanitizeClipboardMaxCount(int count) {
        if (count <= 0) return DEFAULT_CLIPBOARD_MAX_COUNT;
        if (count > 100) return 100;
        return count;
    }

    @NonNull
    public static List<ShortcutEntry> defaultEntries() {
        List<ShortcutEntry> list = new ArrayList<>();
        list.add(new ShortcutEntry("ko", "không"));
        list.add(new ShortcutEntry("k", "không"));
        list.add(new ShortcutEntry("dc", "được"));
        list.add(new ShortcutEntry("đc", "được"));
        list.add(new ShortcutEntry("ntn", "như thế nào"));
        list.add(new ShortcutEntry("bt", "bình thường"));
        list.add(new ShortcutEntry("mng", "mọi người"));
        list.add(new ShortcutEntry("mn", "mọi người"));
        list.add(new ShortcutEntry("sdt", "số điện thoại"));
        return list;
    }

    @NonNull
    public static List<ShortcutEntry> loadEntries(@Nullable Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp == null) {
            return defaultEntries();
        }
        if (!sp.getBoolean(KEY_DEFAULTS_SEEDED, false)) {
            List<ShortcutEntry> defaults = defaultEntries();
            sp.edit()
                    .putString(KEY_SHORTCUTS_JSON, encodeJson(defaults))
                    .putBoolean(KEY_DEFAULTS_SEEDED, true)
                    .apply();
            return defaults;
        }
        String json = sp.getString(KEY_SHORTCUTS_JSON, "[]");
        return decodeJson(json);
    }

    public static void saveEntries(@Nullable Context ctx, @NonNull List<ShortcutEntry> entries) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp != null) {
            sp.edit()
                    .putString(KEY_SHORTCUTS_JSON, encodeJson(entries))
                    .putBoolean(KEY_DEFAULTS_SEEDED, true)
                    .apply();
        }
        cachedSnapshot = null;
    }

    public static void resetDefaults(@Nullable Context ctx) {
        saveEntries(ctx, defaultEntries());
    }

    @NonNull
    public static Snapshot getSnapshot(@Nullable Context ctx) {
        Snapshot snap = cachedSnapshot;
        if (snap != null) {
            return snap;
        }
        boolean enabled = isTextShortcutsEnabled(ctx);
        boolean autoExpand = isAutoExpandOnSpace(ctx);
        List<ShortcutEntry> entries = loadEntries(ctx);
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        for (ShortcutEntry entry : entries) {
            if (isValidShortcutKey(entry.shortcut) && isValidPhrase(entry.phrase)) {
                map.put(entry.shortcut.trim(), entry.phrase);
            }
        }
        Snapshot built = new Snapshot(enabled, autoExpand, map);
        cachedSnapshot = built;
        return built;
    }

    public static boolean isValidShortcutKey(@Nullable String key) {
        if (key == null) return false;
        String trimmed = key.trim();
        if (trimmed.isEmpty() || trimmed.length() > 32) return false;
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isWhitespace(trimmed.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public static boolean isValidPhrase(@Nullable String phrase) {
        return phrase != null && !phrase.trim().isEmpty();
    }

    @NonNull
    public static String encodeJson(@Nullable List<ShortcutEntry> entries) {
        if (entries == null || entries.isEmpty()) return "[]";
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (ShortcutEntry e : entries) {
            if (e == null || !isValidShortcutKey(e.shortcut) || !isValidPhrase(e.phrase)) {
                continue;
            }
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"s\":");
            appendJsonString(sb, e.shortcut.trim());
            sb.append(",\"p\":");
            appendJsonString(sb, e.phrase);
            sb.append('}');
        }
        sb.append(']');
        return sb.toString();
    }

    @NonNull
    public static List<ShortcutEntry> decodeJson(@Nullable String json) {
        List<ShortcutEntry> result = new ArrayList<>();
        if (json == null || json.isEmpty()) return result;
        int len = json.length();
        int i = 0;
        while (i < len) {
            int objStart = json.indexOf('{', i);
            if (objStart < 0) break;
            String sVal = null;
            String pVal = null;
            int pos = objStart + 1;
            while (pos < len) {
                while (pos < len && (json.charAt(pos) <= ' ' || json.charAt(pos) == ',')) pos++;
                if (pos >= len || json.charAt(pos) == '}') {
                    pos++;
                    break;
                }
                if (json.charAt(pos) != '"') {
                    pos++;
                    continue;
                }
                int[] next = new int[1];
                String key = readJsonString(json, pos, next);
                pos = next[0];
                while (pos < len && json.charAt(pos) != ':') pos++;
                if (pos < len) pos++;
                while (pos < len && json.charAt(pos) <= ' ') pos++;
                if (pos < len && json.charAt(pos) == '"') {
                    String val = readJsonString(json, pos, next);
                    pos = next[0];
                    if ("s".equals(key)) sVal = val;
                    else if ("p".equals(key)) pVal = val;
                } else {
                    while (pos < len && json.charAt(pos) != ',' && json.charAt(pos) != '}') pos++;
                }
            }
            if (isValidShortcutKey(sVal) && isValidPhrase(pVal)) {
                result.add(new ShortcutEntry(sVal.trim(), pVal));
            }
            i = pos;
        }
        return result;
    }

    private static String readJsonString(String src, int quotePos, int[] outNext) {
        StringBuilder sb = new StringBuilder();
        int i = quotePos + 1;
        int len = src.length();
        while (i < len) {
            char c = src.charAt(i++);
            if (c == '"') break;
            if (c == '\\' && i < len) {
                char esc = src.charAt(i++);
                switch (esc) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        if (i + 4 <= len) {
                            try {
                                sb.append((char) Integer.parseInt(src.substring(i, i + 4), 16));
                                i += 4;
                            } catch (NumberFormatException ignored) {}
                        }
                        break;
                    default:
                        sb.append(esc);
                        break;
                }
            } else {
                sb.append(c);
            }
        }
        outNext[0] = i;
        return sb.toString();
    }

    private static void appendJsonString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        sb.append('"');
    }
}
