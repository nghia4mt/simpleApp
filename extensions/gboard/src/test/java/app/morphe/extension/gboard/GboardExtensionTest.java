package app.morphe.extension.gboard;

import android.view.KeyEvent;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.morphe.extension.gboard.settings.GboardSettings;
import app.morphe.extension.gboard.shortcuts.TextShortcutsRuntime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GboardExtensionTest {

    @Test
    public void testShortcutsJsonRoundTrip() {
        List<GboardSettings.ShortcutEntry> input = Arrays.asList(
                new GboardSettings.ShortcutEntry("ko", "không"),
                new GboardSettings.ShortcutEntry("dc", "được"),
                new GboardSettings.ShortcutEntry("addr", "Số 1, \"Hà Nội\"\nViệt Nam")
        );
        String json = GboardSettings.encodeJson(input);
        List<GboardSettings.ShortcutEntry> decoded = GboardSettings.decodeJson(json);

        assertEquals(3, decoded.size());
        assertEquals("ko", decoded.get(0).shortcut);
        assertEquals("không", decoded.get(0).phrase);
        assertEquals("dc", decoded.get(1).shortcut);
        assertEquals("được", decoded.get(1).phrase);
        assertEquals("addr", decoded.get(2).shortcut);
        assertEquals("Số 1, \"Hà Nội\"\nViệt Nam", decoded.get(2).phrase);
    }

    @Test
    public void testShortcutValidation() {
        assertTrue(GboardSettings.isValidShortcutKey("ko"));
        assertTrue(GboardSettings.isValidShortcutKey("00h"));
        assertFalse(GboardSettings.isValidShortcutKey(""));
        assertFalse(GboardSettings.isValidShortcutKey("has space"));
        assertFalse(GboardSettings.isValidPhrase("   "));
        assertTrue(GboardSettings.isValidPhrase("không"));
    }

    @Test
    public void testDefaultShortcutsAreAvailable() {
        List<GboardSettings.ShortcutEntry> defaults = GboardSettings.defaultEntries();
        assertTrue(defaults.size() > 0);
        boolean hasKo = false;
        for (GboardSettings.ShortcutEntry entry : defaults) {
            if ("ko".equals(entry.shortcut) && "không".equals(entry.phrase)) {
                hasKo = true;
            }
        }
        assertTrue("Default Vietnamese shortcuts must still be present", hasKo);
    }

    @Test
    public void testRemovedExtensionClassesAreNotBundled() {
        String[] removedClasses = {
                "app.morphe.extension.gboard.clipboard.ClipboardHistoryRuntime",
                "app.morphe.extension.gboard.gestures.SwipeDownHideRuntime",
                "app.morphe.extension.gboard.privacy.GboardTrackerBlocker",
                "app.morphe.extension.gboard.habits.HabitLearner",
                "app.morphe.extension.gboard.settings.GboardHabitsUi",
        };
        for (String className : removedClasses) {
            boolean present;
            try {
                Class.forName(className);
                present = true;
            } catch (ClassNotFoundException expected) {
                present = false;
            }
            assertFalse("Removed Gboard extension class must not be bundled: " + className, present);
        }
    }

    @Test
    public void testRemovedSettingsMethodsAreGone() {
        Set<String> methods = new HashSet<>();
        for (Method method : GboardSettings.class.getDeclaredMethods()) {
            methods.add(method.getName());
        }
        String[] removedMethods = {
                "isAutoExpandOnSpace",
                "setAutoExpandOnSpace",
                "isHabitLearningEnabled",
                "setHabitLearningEnabled",
        };
        for (String method : removedMethods) {
            assertFalse("Removed Gboard setting method must not exist: " + method, methods.contains(method));
        }
    }

    @Test
    public void testShortcutSnapshotKeepsOnlyEnabledFlagAndMaps() {
        Set<String> fields = new HashSet<>();
        for (Field field : GboardSettings.Snapshot.class.getDeclaredFields()) {
            fields.add(field.getName());
        }
        assertEquals(
                new HashSet<>(Arrays.asList("enabled", "exactMap", "lowerMap", "maxShortcutLength")),
                fields);
    }

    @Test
    public void testUndoSuppressesReExpansionOnNextSpace() {
        TextShortcutsRuntime.markUndoneToken("em");
        assertTrue(TextShortcutsRuntime.shouldSuppressAfterUndo("em"));
        assertTrue(TextShortcutsRuntime.shouldSuppressAfterUndo("Em"));
        assertFalse(TextShortcutsRuntime.shouldSuppressAfterUndo("ko"));
        TextShortcutsRuntime.markUndoneToken(null);
    }

    @Test
    public void testShouldClearUndoStateOnEvent() {
        // Internal negative keyCodes (even with string payload like "prime") and KEYCODE_UNKNOWN without printable text must NOT clear undo state
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(-0x27cc, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(-10004, "prime"));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(-10000, "a"));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(-10000, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(-10000, ""));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(-10000, "\u0000"));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_UNKNOWN, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_UNKNOWN, ""));

        // Modifier keys must NOT clear undo state
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_SHIFT_LEFT, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_SHIFT_RIGHT, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_ALT_LEFT, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_ALT_RIGHT, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_CTRL_LEFT, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_CTRL_RIGHT, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_META_LEFT, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_META_RIGHT, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_CAPS_LOCK, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_SYM, null));
        assertFalse(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_FUNCTION, null));

        // Printable text (with non-negative keyCode) and positive non-modifier keyCodes MUST clear undo state
        assertTrue(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_UNKNOWN, "a"));
        assertTrue(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_UNKNOWN, "đ"));
        assertTrue(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_A, null));
        assertTrue(TextShortcutsRuntime.shouldClearUndoStateOnEvent(KeyEvent.KEYCODE_ENTER, null));
    }

    @Test
    public void testInternalEventsDoNotClearSuppressedTokenAfterUndo() {
        TextShortcutsRuntime.markUndoneToken("ko");
        try {
            assertFalse(TextShortcutsRuntime.maybeHandleKeyEvent(-0x27cc, null));
            assertFalse(TextShortcutsRuntime.maybeHandleKeyEvent(-10000, ""));
            assertFalse(TextShortcutsRuntime.maybeHandleKeyEvent(KeyEvent.KEYCODE_SHIFT_LEFT, null));
            assertTrue("Internal/modifier events must not wipe post-undo suppression",
                    TextShortcutsRuntime.shouldSuppressAfterUndo("ko"));
        } finally {
            TextShortcutsRuntime.markUndoneToken(null);
        }
    }
}
