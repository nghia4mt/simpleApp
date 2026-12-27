package app.morphe.extension.gboard.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent settings and text shortcut storage for the Gboard Text shortcuts patch.
 * Mirrors to device-protected storage on Android 7.0+ so shortcuts remain available
 * before first unlock on Direct Boot devices.
 */
public final class GboardSettings {
    private static volatile Context sAppContext;
    private static final String PREFS_NAME = "simpleapp_gboard_prefs";
    /**
     * Preference keys written by Gboard settings/patches that have been removed
     * (tracker blocker, keep recent clipboard, swipe down to hide keyboard,
     * auto-expand toggle, habit learning).
     * Purged once from existing installs so no leftover settings remain on device.
     */
    static final String[] LEGACY_REMOVED_PREF_KEYS = {
            "trackers_disabled",
            "clipboard_keep_enabled",
            "clipboard_max_count",
            "swipe_down_hide_enabled",
            "text_shortcuts_auto_expand",
            "habit_learning_enabled",
    };
    /**
     * Files written by the removed habit learner (device-protected or normal filesDir).
     * Purged once from existing installs without touching any other app files.
     */
    static final String[] LEGACY_HABIT_FILE_NAMES = {
            "simpleapp_gboard_habits.json",
            "simpleapp_gboard_habits.json.bak",
    };
    private static final String KEY_SHORTCUTS_ENABLED = "text_shortcuts_enabled";
    private static final String KEY_SHORTCUTS_JSON = "text_shortcuts_json";
    private static final String KEY_DEFAULTS_SEEDED = "text_shortcuts_seeded_v1";
    private static final String KEY_LIQUID_THEME_ENABLED = "liquid_theme_enabled";
    private static volatile boolean sLegacyPrefsPurged;
    private static volatile boolean sLegacyHabitFilesPurged;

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
        public final Map<String, String> exactMap;
        public final Map<String, String> lowerMap;
        public final int maxShortcutLength;

        Snapshot(boolean enabled, Map<String, String> exactMap) {
            this.enabled = enabled;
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
    private static SharedPreferences openPrefs(@Nullable Context ctx) {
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

    @Nullable
    private static SharedPreferences getPrefs(@Nullable Context ctx) {
        SharedPreferences sp = openPrefs(ctx);
        if (sp != null) {
            purgeLegacyPrefsOnce(sp);
        }
        return sp;
    }

    /**
     * Removes preference values persisted by Gboard patches that are no longer bundled.
     * Safe to call from any thread; runs the deletion at most once per process.
     */
    public static void purgeLegacyPreferences(@Nullable Context ctx) {
        SharedPreferences sp = openPrefs(ctx);
        if (sp != null) {
            purgeLegacyPrefsOnce(sp);
        }
    }

    /**
     * Deletes leftover habit learner JSON data files from both device-protected and normal
     * app storage. Idempotent and safe to call from any thread; runs at most once per process.
     */
    public static void purgeLegacyHabitFiles(@Nullable Context ctx) {
        if (ctx == null || sLegacyHabitFilesPurged) return;
        sLegacyHabitFilesPurged = true;
        try {
            Context app = ctx.getApplicationContext();
            Context base = app != null ? app : ctx;
            deleteLegacyHabitFiles(base.getFilesDir());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    Context dp = base.createDeviceProtectedStorageContext();
                    if (dp != null) {
                        deleteLegacyHabitFiles(dp.getFilesDir());
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Removes only the known habit learner data files inside {@code dir}.
     *
     * @return true when at least one legacy habit file was deleted.
     */
    static boolean deleteLegacyHabitFiles(@Nullable File dir) {
        if (dir == null) return false;
        boolean deleted = false;
        for (String name : LEGACY_HABIT_FILE_NAMES) {
            try {
                File file = new File(dir, name);
                if (file.isFile() && file.delete()) {
                    deleted = true;
                }
            } catch (Throwable ignored) {}
        }
        return deleted;
    }

    private static void purgeLegacyPrefsOnce(@NonNull SharedPreferences sp) {
        if (sLegacyPrefsPurged) return;
        sLegacyPrefsPurged = true;
        removeLegacyPrefs(sp);
    }

    /**
     * Deletes any leftover removed-patch keys while leaving active Text shortcuts settings intact.
     *
     * @return true when at least one legacy key was removed.
     */
    static boolean removeLegacyPrefs(@NonNull SharedPreferences sp) {
        SharedPreferences.Editor editor = null;
        for (String key : LEGACY_REMOVED_PREF_KEYS) {
            if (sp.contains(key)) {
                if (editor == null) {
                    editor = sp.edit();
                }
                editor.remove(key);
            }
        }
        if (editor == null) {
            return false;
        }
        editor.apply();
        return true;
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

    public static boolean isLiquidThemeEnabled(@Nullable Context ctx) {
        SharedPreferences sp = getPrefs(ctx);
        return sp == null || sp.getBoolean(KEY_LIQUID_THEME_ENABLED, true);
    }

    public static void setLiquidThemeEnabled(@Nullable Context ctx, boolean enabled) {
        SharedPreferences sp = getPrefs(ctx);
        if (sp != null) {
            sp.edit().putBoolean(KEY_LIQUID_THEME_ENABLED, enabled).apply();
        }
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
        List<ShortcutEntry> entries = loadEntries(ctx);
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        for (ShortcutEntry entry : entries) {
            if (isValidShortcutKey(entry.shortcut) && isValidPhrase(entry.phrase)) {
                map.put(entry.shortcut.trim(), entry.phrase);
            }
        }
        Snapshot built = new Snapshot(enabled, map);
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
