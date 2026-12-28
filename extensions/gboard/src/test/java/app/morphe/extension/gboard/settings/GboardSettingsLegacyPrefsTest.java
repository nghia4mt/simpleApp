package app.morphe.extension.gboard.settings;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GboardSettingsLegacyPrefsTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Before
    public void resetOneTimePurgeFlag() throws Exception {
        resetStaticBoolean("sLegacyPrefsPurged");
        resetStaticBoolean("sLegacyHabitFilesPurged");
    }

    private static void resetStaticBoolean(String name) throws Exception {
        Field flag = GboardSettings.class.getDeclaredField(name);
        flag.setAccessible(true);
        flag.setBoolean(null, false);
    }

    private static void writeFile(File file) throws Exception {
        Files.write(file.toPath(), "{}".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void testLegacyKeysCoverAllRemovedPatchSettings() {
        Set<String> keys = new HashSet<>(Arrays.asList(GboardSettings.LEGACY_REMOVED_PREF_KEYS));
        assertEquals(
                new HashSet<>(Arrays.asList(
                        "trackers_disabled",
                        "clipboard_keep_enabled",
                        "clipboard_max_count",
                        "swipe_down_hide_enabled",
                        "text_shortcuts_auto_expand",
                        "habit_learning_enabled",
                        "liquid_theme_enabled")),
                keys);
    }

    @Test
    public void testRemoveLegacyPrefsKeepsActiveTextShortcutSettings() {
        FakeSharedPreferences prefs = new FakeSharedPreferences();
        prefs.putBoolean("text_shortcuts_enabled", false);
        prefs.putString("text_shortcuts_json", "[{\"s\":\"ko\",\"p\":\"không\"}]");
        prefs.putBoolean("text_shortcuts_seeded_v1", true);

        prefs.putBoolean("trackers_disabled", false);
        prefs.putBoolean("clipboard_keep_enabled", false);
        prefs.putInt("clipboard_max_count", 30);
        prefs.putBoolean("swipe_down_hide_enabled", false);
        prefs.putBoolean("text_shortcuts_auto_expand", false);
        prefs.putBoolean("habit_learning_enabled", false);
        prefs.putBoolean("liquid_theme_enabled", false);

        assertTrue(GboardSettings.removeLegacyPrefs(prefs));

        for (String legacyKey : GboardSettings.LEGACY_REMOVED_PREF_KEYS) {
            assertFalse("Legacy key must be removed: " + legacyKey, prefs.contains(legacyKey));
        }
        assertFalse(prefs.getBoolean("text_shortcuts_enabled", true));
        assertEquals("[{\"s\":\"ko\",\"p\":\"không\"}]",
                prefs.getString("text_shortcuts_json", "[]"));
        assertTrue(prefs.getBoolean("text_shortcuts_seeded_v1", false));

        // Second run is a no-op once legacy keys are gone.
        assertFalse(GboardSettings.removeLegacyPrefs(prefs));
    }

    @Test
    public void testPurgeLegacyPreferencesRunsOnceThroughContext() {
        FakeSharedPreferences prefs = new FakeSharedPreferences();
        prefs.putBoolean("trackers_disabled", true);
        prefs.putBoolean("text_shortcuts_auto_expand", false);
        prefs.putBoolean("habit_learning_enabled", false);
        prefs.putBoolean("liquid_theme_enabled", true);
        prefs.putBoolean("text_shortcuts_enabled", false);
        Context context = new FakeContext(prefs);

        GboardSettings.purgeLegacyPreferences(context);

        assertFalse(prefs.contains("trackers_disabled"));
        assertFalse(prefs.contains("text_shortcuts_auto_expand"));
        assertFalse(prefs.contains("habit_learning_enabled"));
        assertFalse(prefs.contains("liquid_theme_enabled"));
        assertFalse(prefs.getBoolean("text_shortcuts_enabled", true));

        // Re-added legacy key is not touched after the one-time purge already ran.
        prefs.putBoolean("trackers_disabled", true);
        GboardSettings.purgeLegacyPreferences(context);
        assertTrue(prefs.contains("trackers_disabled"));
    }

    @Test
    public void testLegacyHabitFileNamesCoverRemovedHabitLearnerFiles() {
        Set<String> names = new HashSet<>(Arrays.asList(GboardSettings.LEGACY_HABIT_FILE_NAMES));
        assertEquals(
                new HashSet<>(Arrays.asList(
                        "simpleapp_gboard_habits.json",
                        "simpleapp_gboard_habits.json.bak")),
                names);
    }

    @Test
    public void testDeleteLegacyHabitFilesRemovesOnlyHabitData() throws Exception {
        File dir = tempFolder.newFolder("files");
        File main = new File(dir, "simpleapp_gboard_habits.json");
        File bak = new File(dir, "simpleapp_gboard_habits.json.bak");
        File other = new File(dir, "other.json");
        File exported = new File(dir, "simpleApp-gboard-habits.json");
        writeFile(main);
        writeFile(bak);
        writeFile(other);
        writeFile(exported);

        assertTrue(GboardSettings.deleteLegacyHabitFiles(dir));
        assertFalse(main.exists());
        assertFalse(bak.exists());
        assertTrue(other.exists());
        assertTrue("User-exported file must not be touched", exported.exists());

        assertFalse("Second delete must be a safe no-op", GboardSettings.deleteLegacyHabitFiles(dir));
        assertFalse(GboardSettings.deleteLegacyHabitFiles(null));
    }

    @Test
    public void testPurgeLegacyHabitFilesRunsOnceThroughContext() throws Exception {
        FakeSharedPreferences prefs = new FakeSharedPreferences();
        prefs.putBoolean("text_shortcuts_enabled", false);
        prefs.putString("text_shortcuts_json", "[{\"s\":\"ko\",\"p\":\"không\"}]");
        File dir = tempFolder.newFolder("ctxfiles");
        File main = new File(dir, "simpleapp_gboard_habits.json");
        File bak = new File(dir, "simpleapp_gboard_habits.json.bak");
        File other = new File(dir, "keep.json");
        writeFile(main);
        writeFile(bak);
        writeFile(other);
        Context context = new FakeContext(prefs, dir);

        GboardSettings.purgeLegacyHabitFiles(context);

        assertFalse(main.exists());
        assertFalse(bak.exists());
        assertTrue(other.exists());
        assertFalse(prefs.getBoolean("text_shortcuts_enabled", true));
        assertEquals("[{\"s\":\"ko\",\"p\":\"không\"}]",
                prefs.getString("text_shortcuts_json", "[]"));

        // Re-created file is not touched after the one-time purge already ran.
        writeFile(main);
        GboardSettings.purgeLegacyHabitFiles(context);
        assertTrue(main.exists());
    }

    private static final class FakeContext extends ContextWrapper {
        private final SharedPreferences prefs;
        private final File filesDir;

        FakeContext(SharedPreferences prefs) {
            this(prefs, null);
        }

        FakeContext(SharedPreferences prefs, File filesDir) {
            super(null);
            this.prefs = prefs;
            this.filesDir = filesDir;
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public Context createDeviceProtectedStorageContext() {
            return this;
        }

        @Override
        public SharedPreferences getSharedPreferences(String name, int mode) {
            return prefs;
        }

        @Override
        public File getFilesDir() {
            return filesDir;
        }
    }

    private static final class FakeSharedPreferences implements SharedPreferences {
        private final Map<String, Object> values = new HashMap<>();

        void putBoolean(String key, boolean value) {
            values.put(key, value);
        }

        void putInt(String key, int value) {
            values.put(key, value);
        }

        void putString(String key, String value) {
            values.put(key, value);
        }

        @Override
        public Map<String, ?> getAll() {
            return new HashMap<>(values);
        }

        @Override
        public String getString(String key, String defValue) {
            Object value = values.get(key);
            return value instanceof String ? (String) value : defValue;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Set<String> getStringSet(String key, Set<String> defValues) {
            Object value = values.get(key);
            return value instanceof Set ? (Set<String>) value : defValues;
        }

        @Override
        public int getInt(String key, int defValue) {
            Object value = values.get(key);
            return value instanceof Integer ? (Integer) value : defValue;
        }

        @Override
        public long getLong(String key, long defValue) {
            Object value = values.get(key);
            return value instanceof Long ? (Long) value : defValue;
        }

        @Override
        public float getFloat(String key, float defValue) {
            Object value = values.get(key);
            return value instanceof Float ? (Float) value : defValue;
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            Object value = values.get(key);
            return value instanceof Boolean ? (Boolean) value : defValue;
        }

        @Override
        public boolean contains(String key) {
            return values.containsKey(key);
        }

        @Override
        public Editor edit() {
            return new FakeEditor();
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener listener) {}

        @Override
        public void unregisterOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener listener) {}

        private final class FakeEditor implements Editor {
            private final Map<String, Object> pending = new HashMap<>();
            private final Set<String> removals = new HashSet<>();
            private boolean clear;

            @Override
            public Editor putString(String key, String value) {
                pending.put(key, value);
                removals.remove(key);
                return this;
            }

            @Override
            public Editor putStringSet(String key, Set<String> values) {
                pending.put(key, values);
                removals.remove(key);
                return this;
            }

            @Override
            public Editor putInt(String key, int value) {
                pending.put(key, value);
                removals.remove(key);
                return this;
            }

            @Override
            public Editor putLong(String key, long value) {
                pending.put(key, value);
                removals.remove(key);
                return this;
            }

            @Override
            public Editor putFloat(String key, float value) {
                pending.put(key, value);
                removals.remove(key);
                return this;
            }

            @Override
            public Editor putBoolean(String key, boolean value) {
                pending.put(key, value);
                removals.remove(key);
                return this;
            }

            @Override
            public Editor remove(String key) {
                pending.remove(key);
                removals.add(key);
                return this;
            }

            @Override
            public Editor clear() {
                clear = true;
                return this;
            }

            @Override
            public boolean commit() {
                apply();
                return true;
            }

            @Override
            public void apply() {
                if (clear) {
                    values.clear();
                }
                for (String key : removals) {
                    values.remove(key);
                }
                values.putAll(pending);
            }
        }
    }
}
