package app.morphe.extension.gboard;

import android.view.KeyEvent;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import app.morphe.extension.gboard.habits.HabitLearner;
import app.morphe.extension.gboard.settings.GboardSettings;
import app.morphe.extension.gboard.shortcuts.TextShortcutsRuntime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class GboardExtensionTest {

    @Before
    public void setUp() {
        HabitLearner.clearAll(null);
    }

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
    public void testHabit25sDelayPreventsLearningDeletedTypo() {
        long t0 = 10_000L;
        HabitLearner.recordCommittedWordAt(null, "khogn", " ", true, t0);
        // Before 25s elapses, user deletes the typo
        HabitLearner.onWordDeletedAt("khogn", t0 + 2_000L);
        // Advance past 25s and flush
        HabitLearner.flushDuePending(t0 + HabitLearner.PENDING_COMMIT_DELAY_MS + 1_000L);

        HabitLearner.StatsSummary stats = HabitLearner.getStats(null);
        assertEquals("Deleted typo should not be learned", 0, stats.totalWords);
    }

    @Test
    public void testHabitDeleteRetypeCreatesAutoCorrectionRule() {
        long t0 = 50_000L;
        HabitLearner.recordCommittedWordAt(null, "khogn", " ", true, t0);
        HabitLearner.onWordDeletedAt("khogn", t0 + 1_500L);
        HabitLearner.recordCommittedWordAt(null, "không", " ", true, t0 + 3_000L);

        assertEquals("không", HabitLearner.lookupLearnedCorrection(null, "khogn"));
        assertEquals("Không", HabitLearner.lookupLearnedCorrection(null, "Khogn"));
        assertEquals("KHÔNG", HabitLearner.lookupLearnedCorrection(null, "KHOGN"));
        assertNull(HabitLearner.lookupLearnedCorrection(null, "không"));
    }

    @Test
    public void testHabitVocabularyNgramsAndSentenceDensity() {
        long t = 100_000L;
        HabitLearner.recordCommittedWordAt(null, "xin", " ", true, t);
        HabitLearner.recordCommittedWordAt(null, "chào", " ", true, t + 100);
        HabitLearner.recordCommittedWordAt(null, "bạn", ".", true, t + 200);
        HabitLearner.recordCommittedWordAt(null, "hello", " ", true, t + 300);
        HabitLearner.recordCommittedWordAt(null, "world", "!", true, t + 400);

        HabitLearner.StatsSummary stats = HabitLearner.getStats(null);
        assertEquals(2, stats.viWords); // chào, bạn
        assertEquals(3, stats.enWords); // xin, hello, world
        assertEquals(5, stats.totalWords);
        assertEquals(3, stats.ngramCount); // "xin chào", "chào bạn", "hello world"
        assertEquals(2, stats.bosCount); // "xin", "hello"
        assertEquals(2, stats.sentencesAnalyzed);
        assertTrue(stats.avgDensity > 1.4f && stats.avgDensity < 1.6f);

        HabitLearner.deleteWord(null, "hello");
        assertEquals(4, HabitLearner.getStats(null).totalWords);

        HabitLearner.clearAll(null);
        assertEquals(0, HabitLearner.getStats(null).totalWords);
        assertEquals(0, HabitLearner.getStats(null).ngramCount);
    }

    @Test
    public void testShortDistinctWordsNotLearnedAsTypo() {
        long t0 = 200_000L;
        HabitLearner.recordCommittedWordAt(null, "em", " ", true, t0);
        HabitLearner.onWordDeletedAt("em", t0 + 1_000L);
        HabitLearner.recordCommittedWordAt(null, "làm", " ", true, t0 + 2_000L);

        assertNull("Distinct short words like em/làm must not become an auto-correction rule",
                HabitLearner.lookupLearnedCorrection(null, "em"));

        // Single-char typo on short word still works (e.g. đag -> đang)
        HabitLearner.recordCommittedWordAt(null, "đag", " ", true, t0 + 5_000L);
        HabitLearner.onWordDeletedAt("đag", t0 + 6_000L);
        HabitLearner.recordCommittedWordAt(null, "đang", " ", true, t0 + 7_000L);
        assertEquals("đang", HabitLearner.lookupLearnedCorrection(null, "đag"));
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

    @Test
    public void testHabitLookupWordUnaccentedNgramAndTypo() {
        long t = 500_000L;
        // 1. Unaccented -> accented Vietnamese (requires count >= 2)
        HabitLearner.recordCommittedWordAt(null, "được", ".", true, t);
        HabitLearner.recordCommittedWordAt(null, "được", ".", true, t + 100);

        // 2. N-gram tie-breaking between equal-count candidates sharing unaccented base "nam"
        HabitLearner.recordCommittedWordAt(null, "một", " ", true, t + 200);
        HabitLearner.recordCommittedWordAt(null, "năm", ".", true, t + 300);
        HabitLearner.recordCommittedWordAt(null, "một", " ", true, t + 400);
        HabitLearner.recordCommittedWordAt(null, "năm", ".", true, t + 500);

        HabitLearner.recordCommittedWordAt(null, "chăn", " ", true, t + 600);
        HabitLearner.recordCommittedWordAt(null, "nằm", ".", true, t + 700);
        HabitLearner.recordCommittedWordAt(null, "chăn", " ", true, t + 800);
        HabitLearner.recordCommittedWordAt(null, "nằm", ".", true, t + 900);

        // 3. 1-char typo on learned word (requires length >= 4 and count >= 3)
        HabitLearner.recordCommittedWordAt(null, "nghiêm", ".", true, t + 1_000);
        HabitLearner.recordCommittedWordAt(null, "nghiêm", ".", true, t + 1_100);
        HabitLearner.recordCommittedWordAt(null, "nghiêm", ".", true, t + 1_200);

        HabitLearner.flushAllPending(null);

        assertEquals("được", HabitLearner.lookupHabitWord(null, "duoc", null));
        assertEquals("Được", HabitLearner.lookupHabitWord(null, "Duoc", null));
        assertEquals("ĐƯỢC", HabitLearner.lookupHabitWord(null, "DUOC", null));

        assertEquals("năm", HabitLearner.lookupHabitWord(null, "nam", "một"));
        assertEquals("nằm", HabitLearner.lookupHabitWord(null, "nam", "chăn"));

        assertEquals("nghiêm", HabitLearner.lookupHabitWord(null, "nghiêp", null));
        assertEquals("nghiêm", HabitLearner.lookupHabitWord(null, "nghiê", null));
        assertNull(HabitLearner.lookupHabitWord(null, "nghiêm", null));
    }

    @Test
    public void testClipboardRetentionKeepsLatest10AndPrimary() {
        assertEquals(10, GboardSettings.DEFAULT_CLIPBOARD_MAX_COUNT);
        assertEquals(10, GboardSettings.sanitizeClipboardMaxCount(0));
        assertEquals(10, GboardSettings.sanitizeClipboardMaxCount(-5));
        assertEquals(100, GboardSettings.sanitizeClipboardMaxCount(500));
        assertEquals(20, GboardSettings.sanitizeClipboardMaxCount(20));

        // First 10 rows are always kept regardless of age (no 1-hour expiry)
        assertTrue(app.morphe.extension.gboard.clipboard.ClipboardHistoryRuntime.shouldKeepUnpinnedRow(0, 10, 1L, 999L));
        assertTrue(app.morphe.extension.gboard.clipboard.ClipboardHistoryRuntime.shouldKeepUnpinnedRow(9, 10, 1L, 999L));
        // 11th row is pruned unless it matches primaryTimestamp
        assertFalse(app.morphe.extension.gboard.clipboard.ClipboardHistoryRuntime.shouldKeepUnpinnedRow(10, 10, 1L, 999L));
        assertTrue(app.morphe.extension.gboard.clipboard.ClipboardHistoryRuntime.shouldKeepUnpinnedRow(10, 10, 999L, 999L));
    }

    @Test
    public void testHabitExportImportOverwriteRoundTrip() {
        long t = 300_000L;
        HabitLearner.recordCommittedWordAt(null, "xin", " ", true, t);
        HabitLearner.recordCommittedWordAt(null, "chào", " ", true, t + 100);
        HabitLearner.recordCommittedWordAt(null, "bạn", ".", true, t + 200);
        HabitLearner.recordCommittedWordAt(null, "khogn", " ", true, t + 500);
        HabitLearner.onWordDeletedAt("khogn", t + 1_000L);
        HabitLearner.recordCommittedWordAt(null, "không", " ", true, t + 1_500L);

        String exported = HabitLearner.exportToJson(null);
        assertTrue(exported.contains("\"format\": \"simpleapp_gboard_habits_v1\""));
        assertTrue(exported.contains("\"chào\""));
        assertTrue(exported.contains("\"khogn\":\"không\""));

        HabitLearner.clearAll(null);
        assertEquals(0, HabitLearner.getStats(null).totalWords);
        assertNull(HabitLearner.lookupLearnedCorrection(null, "khogn"));

        HabitLearner.ImportResult res = HabitLearner.importFromJson(null, exported, false);
        assertTrue("Import result must not be null", res != null);
        assertEquals(4, res.wordsImported);
        assertEquals(1, res.correctionsImported);
        assertEquals(1, res.sentencesImported);

        HabitLearner.StatsSummary restored = HabitLearner.getStats(null);
        assertEquals(4, restored.totalWords);
        assertEquals(3, restored.ngramCount);
        assertEquals(1, restored.correctionCount);
        assertEquals(1, restored.sentencesAnalyzed);
        assertEquals("không", HabitLearner.lookupLearnedCorrection(null, "khogn"));
    }

    @Test
    public void testHabitImportMergeAndInvalidJson() {
        long t = 400_000L;
        HabitLearner.recordCommittedWordAt(null, "xin", " ", true, t);
        HabitLearner.recordCommittedWordAt(null, "chào", ".", true, t + 100);
        String backup = HabitLearner.exportToJson(null);

        // Add another word locally before merging
        HabitLearner.recordCommittedWordAt(null, "cảm", " ", true, t + 500);
        HabitLearner.recordCommittedWordAt(null, "ơn", ".", true, t + 600);

        HabitLearner.ImportResult merged = HabitLearner.importFromJson(null, backup, true);
        assertTrue("Merge result must not be null", merged != null);
        HabitLearner.StatsSummary afterMerge = HabitLearner.getStats(null);
        assertEquals(4, afterMerge.totalWords);
        assertEquals(3, afterMerge.sentencesAnalyzed); // 2 existing + 1 imported

        // Verify counts were summed for "xin" (1 existing + 1 imported = 2)
        int xinCount = 0;
        for (HabitLearner.WordStat ws : HabitLearner.listWords(null, null)) {
            if ("xin".equals(ws.word)) xinCount = ws.count;
        }
        assertEquals(2, xinCount);

        // Invalid JSON must return null without wiping existing data
        assertNull(HabitLearner.importFromJson(null, "", true));
        assertNull(HabitLearner.importFromJson(null, "not json", false));
        assertNull(HabitLearner.importFromJson(null, "{\"foo\": 123}", false));
        assertEquals(4, HabitLearner.getStats(null).totalWords);
    }

    @Test
    public void testSwipeDownHideGestureDetection() {
        float density = 3.0f;
        // Valid fast downward swipe (100dp down, 10dp sideways in 150ms)
        assertTrue(app.morphe.extension.gboard.gestures.SwipeDownHideRuntime.shouldTriggerSwipeDown(
                10f * density, 100f * density, 150L, density, false));

        // Too short (40dp < 80dp)
        assertFalse(app.morphe.extension.gboard.gestures.SwipeDownHideRuntime.shouldTriggerSwipeDown(
                0f, 40f * density, 120L, density, false));

        // Too slow / duration too long (500ms > 380ms)
        assertFalse(app.morphe.extension.gboard.gestures.SwipeDownHideRuntime.shouldTriggerSwipeDown(
                0f, 120f * density, 500L, density, false));

        // Horizontal/diagonal glide typing (80dp right, 100dp down)
        assertFalse(app.morphe.extension.gboard.gestures.SwipeDownHideRuntime.shouldTriggerSwipeDown(
                80f * density, 100f * density, 150L, density, false));

        // Upward swipe
        assertFalse(app.morphe.extension.gboard.gestures.SwipeDownHideRuntime.shouldTriggerSwipeDown(
                0f, -120f * density, 150L, density, false));

        // Multi-touch disqualified
        assertFalse(app.morphe.extension.gboard.gestures.SwipeDownHideRuntime.shouldTriggerSwipeDown(
                0f, 120f * density, 150L, density, true));
    }
}
