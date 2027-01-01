package app.morphe.extension.gboard.clipboard;

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.database.CharArrayBuffer;
import android.database.ContentObserver;
import android.database.Cursor;
import android.database.DataSetObserver;
import android.net.Uri;
import android.os.Bundle;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ClipboardHistoryRuntimeTest {
    private static final String SPEC_18_8_3 = "frc,frd,fsl,fsc,fqz,fsg";
    private static final String SPEC_18_8_4 = "fre,frf,fsn,fse,frb,fsi";

    private Context context;

    @Before
    public void setUp() throws Exception {
        context = new FakeContext();
        ClipboardHistoryRuntime.clearHandlesCacheForTest();
        resetStub("fsg");
        resetStub("fsi");
        ClipboardHistoryRuntime.setTargetClassNamesForTest(SPEC_18_8_3);
    }

    private static void resetStub(String className) throws Exception {
        Class<?> queryUtils = Class.forName(className);
        java.lang.reflect.Method reset = queryUtils.getDeclaredMethod("reset");
        reset.setAccessible(true);
        reset.invoke(null);
    }

    @Test
    public void testRetentionConstantsAndPredicates() {
        assertEquals(10, ClipboardHistoryRuntime.MAX_RECENT_ITEMS);
        assertEquals(0, ClipboardHistoryRuntime.recentLimit(0, 10));
        assertEquals(0, ClipboardHistoryRuntime.recentLimit(-3, 10));
        assertEquals(7, ClipboardHistoryRuntime.recentLimit(7, 10));
        assertEquals(10, ClipboardHistoryRuntime.recentLimit(15, 10));
        assertEquals(15, ClipboardHistoryRuntime.recentLimit(15, -1));

        // First 10 rows kept regardless of age (no 1-hour expiry).
        assertTrue(ClipboardHistoryRuntime.shouldKeepUnpinnedRow(0, 10, 1L, 999L));
        assertTrue(ClipboardHistoryRuntime.shouldKeepUnpinnedRow(9, 10, 1L, 999L));
        // 11th+ row pruned unless it matches a positive primary timestamp.
        assertFalse(ClipboardHistoryRuntime.shouldKeepUnpinnedRow(10, 10, 1L, 999L));
        assertTrue(ClipboardHistoryRuntime.shouldKeepUnpinnedRow(10, 10, 999L, 999L));
        assertFalse(ClipboardHistoryRuntime.shouldKeepUnpinnedRow(10, 10, 0L, 0L));
        assertTrue(ClipboardHistoryRuntime.shouldKeepUnpinnedRow(100, -1, 1L, 999L));
    }

    @Test
    public void testTimestampToEpochMillis() throws Throwable {
        assertEquals(1234L, ClipboardHistoryRuntime.timestampToEpochMillis(Long.valueOf(1234L)));
        assertEquals(42L, ClipboardHistoryRuntime.timestampToEpochMillis(Integer.valueOf(42)));
        assertEquals(5678L, ClipboardHistoryRuntime.timestampToEpochMillis(newInstant(5678L)));

        try {
            ClipboardHistoryRuntime.timestampToEpochMillis(null);
            fail("Expected failure for null timestamp");
        } catch (IllegalStateException expected) {
            // expected
        }

        try {
            ClipboardHistoryRuntime.timestampToEpochMillis("not-a-timestamp");
            fail("Expected failure for incompatible timestamp");
        } catch (NoSuchMethodException expected) {
            // expected
        }
    }

    @Test
    public void testLoaderDisablesExpiryAndKeepsTop10RecentPlusAllPinnedAndSpecial() throws Exception {
        long oldBase = 1_000_000L; // Far older than 1 hour.
        List<Object> clips = new ArrayList<>();
        List<Object> expectedRecent = new ArrayList<>();
        List<Object> expectedPinned = new ArrayList<>();
        List<Object> expectedSpecial = new ArrayList<>();

        for (int i = 0; i < 15; i++) {
            Object clip = newClip(i + 1L, newInstant(oldBase - i * 1_000L), false, false);
            clips.add(clip);
            if (i < 10) {
                expectedRecent.add(clip);
            }
        }
        for (int i = 0; i < 107; i++) {
            Object pinned = newClip(100L + i, newInstant(oldBase - 50_000L - i * 1_000L), true, false);
            clips.add(pinned);
            expectedPinned.add(pinned);
        }
        for (int i = 0; i < 3; i++) {
            Object special = newClip(300L + i, newInstant(oldBase - 200_000L - i * 1_000L), false, true);
            clips.add(special);
            expectedSpecial.add(special);
        }
        setQueryItems(clips);

        Object resultObj = ClipboardHistoryRuntime.maybeBuildLoaderResult(newLoaderCallable());
        assertNotNull(resultObj);
        List<?> result = (List<?>) resultObj;

        Object recentHeader = header("a");
        Object pinnedHeader = header("b");
        Object specialHeader = header("c");

        assertEquals(Arrays.asList("0"), getStaticList("fsg", "recordedSelectionArgs"));
        assertEquals(0, result.indexOf(recentHeader));
        assertEquals(11, result.indexOf(pinnedHeader));
        assertEquals(119, result.indexOf(specialHeader));
        assertEquals(expectedRecent, result.subList(1, 11));
        assertEquals(expectedPinned, result.subList(12, 119));
        assertEquals(expectedSpecial, result.subList(120, 123));
    }

    @Test
    public void testLoaderHandlesPrimaryClipAndHeaderSentinelsWithoutDuplicates() throws Exception {
        long base = 500_000L;
        List<Object> clips = new ArrayList<>();
        clips.add(null);
        clips.add(header("a"));
        for (int i = 0; i < 12; i++) {
            clips.add(newClip(i + 1L, newInstant(base - i * 1_000L), false, false));
        }
        Object pinnedPrimary = newClip(50L, newInstant(base - 20_000L), true, false);
        Object specialPrimary = newClip(60L, newInstant(base - 30_000L), false, true);
        clips.add(pinnedPrimary);
        clips.add(specialPrimary);
        setQueryItems(clips);

        // Unpinned primary older than top 10 is prepended while keeping recent capped at 10.
        setStaticLong("fsl", "primaryTimestamp", base - 11_000L);
        List<?> withUnpinnedPrimary = (List<?>) ClipboardHistoryRuntime.maybeBuildLoaderResult(
                newLoaderCallable());
        assertEquals(11, withUnpinnedPrimary.indexOf(header("b")));
        assertEquals(clips.get(13), withUnpinnedPrimary.get(1)); // id=12
        assertEquals(1, occurrences(withUnpinnedPrimary, clips.get(13)));

        // Pinned primary stays only in pinned section.
        setStaticLong("fsl", "primaryTimestamp", base - 20_000L);
        List<?> withPinnedPrimary = (List<?>) ClipboardHistoryRuntime.maybeBuildLoaderResult(
                newLoaderCallable());
        assertEquals(1, occurrences(withPinnedPrimary, pinnedPrimary));
        assertTrue(withPinnedPrimary.indexOf(pinnedPrimary) > withPinnedPrimary.indexOf(header("b")));

        // Special primary stays only in special section.
        setStaticLong("fsl", "primaryTimestamp", base - 30_000L);
        List<?> withSpecialPrimary = (List<?>) ClipboardHistoryRuntime.maybeBuildLoaderResult(
                newLoaderCallable());
        assertEquals(1, occurrences(withSpecialPrimary, specialPrimary));
        assertTrue(withSpecialPrimary.indexOf(specialPrimary) > withSpecialPrimary.indexOf(header("c")));
    }

    @Test
    public void testLoaderFallsBackSafelyOnNullAndInvalidData() throws Exception {
        assertNull(ClipboardHistoryRuntime.maybeBuildLoaderResult(null));
        assertNull(ClipboardHistoryRuntime.maybeBuildLoaderResult(new Object()));

        // Corrupted clip triggers fallback to null rather than crashing.
        setQueryItems(Arrays.asList(new Object()));
        assertNull(ClipboardHistoryRuntime.maybeBuildLoaderResult(newLoaderCallable()));

        // Empty list still yields the 3 headers cleanly.
        setQueryItems(new ArrayList<>());
        List<?> empty = (List<?>) ClipboardHistoryRuntime.maybeBuildLoaderResult(newLoaderCallable());
        assertEquals(Arrays.asList(header("a"), header("b"), header("c")), empty);
    }

    @Test
    public void testPruneEntryUsesUriType2AndHandlesNullUriWithoutDeleting() throws Exception {
        assertFalse(ClipboardHistoryRuntime.handleCustomPrune(null));
        assertFalse(ClipboardHistoryRuntime.handleCustomPrune(new Object()));

        Object handler = newDataHandler(false, 15);
        assertTrue(ClipboardHistoryRuntime.handleCustomPrune(handler));
        assertEquals(2, getStaticInt("fsg", "lastUriType"));
        assertEquals(-1L, getStaticLong("fsg", "lastUriId"));
        assertTrue(getStaticList("fsg", "deletedIds").isEmpty());
        assertEquals(15, ((AtomicInteger) getField(handler, "f")).get());
    }

    @Test
    public void testPruneKeeps10NewestAndPrimaryCleansUpBeforeDeleteAndUpdatesCount() throws Exception {
        List<long[]> rows = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            rows.add(new long[] { i + 1L, 1_000_000L - i * 1_000L });
        }
        // Primary timestamp matches row 13 (index 12, older than top 10).
        setStaticLong("fsl", "primaryTimestamp", 1_000_000L - 12 * 1_000L);
        FakeCursor cursor = new FakeCursor(rows);
        setStaticField("fsl", "nextCursor", cursor);

        Object handler = newDataHandler(false, 15);
        boolean handled = ClipboardHistoryRuntime.handleCustomPruneForTest(
                handler,
                null,
                new ClipboardHistoryRuntime.TotalCountReader() {
                    @Override
                    public int readCount(Context ctx, Uri clipboardUri) {
                        return 11;
                    }
                });

        assertTrue(handled);
        assertTrue(cursor.closed);
        assertEquals(Arrays.asList(11L, 12L, 14L, 15L), getStaticList("fsg", "deletedIds"));
        assertEquals(
                Arrays.asList(
                        "query:0",
                        "cleanup:11",
                        "cleanup:12",
                        "cleanup:14",
                        "cleanup:15",
                        "delete:11",
                        "delete:12",
                        "delete:14",
                        "delete:15"),
                getStaticList("fsl", "events"));
        assertEquals(11, ((AtomicInteger) getField(handler, "f")).get());
    }

    @Test
    public void testPruneNoOpAtOrBelow10AndSkipsWhenDisabled() throws Exception {
        List<long[]> tenOldRows = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tenOldRows.add(new long[] { i + 1L, 1_000L - i * 10L });
        }
        FakeCursor cursor = new FakeCursor(tenOldRows);
        setStaticField("fsl", "nextCursor", cursor);

        Object handler = newDataHandler(false, 10);
        assertTrue(ClipboardHistoryRuntime.handleCustomPruneForTest(
                handler, null, (ctx, uri) -> 10));
        assertTrue(cursor.closed);
        assertTrue(getStaticList("fsg", "deletedIds").isEmpty());

        Object disabledHandler = newDataHandler(true, 15);
        assertTrue(ClipboardHistoryRuntime.handleCustomPruneForTest(
                disabledHandler, null, (ctx, uri) -> 0));
        assertEquals(15, ((AtomicInteger) getField(disabledHandler, "f")).get());
    }

    @Test
    public void testPruneFailureBoundariesNeverDeleteOrFallbackToStock() throws Exception {
        // Cleanup failure aborts before deleteClipsMethod.
        List<long[]> rows = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            rows.add(new long[] { i + 1L, 100_000L - i * 1_000L });
        }
        setStaticLong("fsl", "cleanupFailureId", 11L);
        FakeCursor cleanupFailCursor = new FakeCursor(rows);
        setStaticField("fsl", "nextCursor", cleanupFailCursor);
        Object handler = newDataHandler(false, 12);
        assertTrue(ClipboardHistoryRuntime.handleCustomPruneForTest(
                handler, null, (ctx, uri) -> 5));
        assertTrue(cleanupFailCursor.closed);
        assertTrue(getStaticList("fsg", "deletedIds").isEmpty());
        assertEquals(12, ((AtomicInteger) getField(handler, "f")).get());

        // Cursor close failure aborts before deleteClipsMethod.
        setStaticLong("fsl", "cleanupFailureId", Long.MIN_VALUE);
        getStaticList("fsl", "events").clear();
        FakeCursor closeFailCursor = new FakeCursor(rows);
        closeFailCursor.failOnClose = true;
        setStaticField("fsl", "nextCursor", closeFailCursor);
        assertTrue(ClipboardHistoryRuntime.handleCustomPruneForTest(
                handler, null, (ctx, uri) -> 5));
        assertTrue(getStaticList("fsg", "deletedIds").isEmpty());
        assertEquals(12, ((AtomicInteger) getField(handler, "f")).get());

        // Query exception, null cursor, and closed cursor all return true safely.
        setStaticBoolean("fsl", "failQuery", true);
        assertTrue(ClipboardHistoryRuntime.handleCustomPruneForTest(
                handler, null, (ctx, uri) -> 0));
        setStaticBoolean("fsl", "failQuery", false);
        setStaticField("fsl", "nextCursor", null);
        assertTrue(ClipboardHistoryRuntime.handleCustomPruneForTest(
                handler, null, (ctx, uri) -> 0));
        FakeCursor alreadyClosed = new FakeCursor(rows);
        alreadyClosed.close();
        setStaticField("fsl", "nextCursor", alreadyClosed);
        assertTrue(ClipboardHistoryRuntime.handleCustomPruneForTest(
                handler, null, (ctx, uri) -> 0));

        // Unavailable recount (-1) preserves last known AtomicInteger.
        FakeCursor okCursor = new FakeCursor(rows);
        setStaticField("fsl", "nextCursor", okCursor);
        assertTrue(ClipboardHistoryRuntime.handleCustomPruneForTest(
                handler, null, (ctx, uri) -> -1));
        assertEquals(Arrays.asList(11L, 12L), getStaticList("fsg", "deletedIds"));
        assertEquals(12, ((AtomicInteger) getField(handler, "f")).get());
    }

    @Test
    public void testTrimKeeps10RecentPreservesPinnedAndSpecialAndValidatesTail() throws Exception {
        assertFalse(ClipboardHistoryRuntime.handleCustomTrim(null));
        assertFalse(ClipboardHistoryRuntime.handleCustomTrim(new Object()));

        List<Object> items = new ArrayList<>();
        items.add(header("a"));
        for (int i = 0; i < 13; i++) {
            items.add(newClip(i + 1L, newInstant(10_000L - i * 100L), false, false));
        }
        items.add(header("b"));
        for (int i = 0; i < 107; i++) {
            items.add(newClip(200L + i, newInstant(5_000L - i), true, false));
        }
        items.add(header("c"));
        items.add(newClip(500L, newInstant(100L), false, true));
        items.add(newClip(501L, newInstant(90L), false, true));

        Object adapter = newAdapter(items, 13, 2);
        assertTrue(ClipboardHistoryRuntime.handleCustomTrim(adapter));
        assertEquals(10, getInt(adapter, "o"));
        assertEquals(107, getInt(adapter, "p"));
        assertEquals(2, getInt(adapter, "z"));
        assertEquals(1, getInt(adapter, "refreshCount"));
        assertEquals(header("b"), items.get(11));
        Field removedField = adapter.getClass().getSuperclass().getDeclaredField("removed");
        removedField.setAccessible(true);
        assertEquals(Arrays.asList(13, 12, 11), removedField.get(adapter));

        // <= 10 recent is a no-op.
        assertTrue(ClipboardHistoryRuntime.handleCustomTrim(adapter));
        assertEquals(1, getInt(adapter, "refreshCount"));

        // Invalid items in tail (pinned, special, header, null) prevent any removal.
        Object[] invalidTailItems = new Object[] {
                newClip(900L, newInstant(1L), true, false),
                newClip(901L, newInstant(1L), false, true),
                header("a"),
                null,
        };
        for (Object invalid : invalidTailItems) {
            List<Object> bad = new ArrayList<>();
            bad.add(header("a"));
            for (int i = 0; i < 10; i++) {
                bad.add(newClip(i + 1L, newInstant(1_000L - i), false, false));
            }
            bad.add(invalid);
            bad.add(header("b"));
            bad.add(header("c"));
            List<Object> snapshot = new ArrayList<>(bad);
            Object badAdapter = newAdapter(bad, 11, 0);
            assertTrue(ClipboardHistoryRuntime.handleCustomTrim(badAdapter));
            assertEquals(snapshot, bad);
            assertEquals(0, getInt(badAdapter, "refreshCount"));
        }

        // Partial removal failure still invokes recount in finally and returns true.
        List<Object> failingList = new ArrayList<Object>() {
            @Override
            public Object remove(int index) {
                if (index == 11) {
                    throw new IllegalStateException("remove failed");
                }
                return super.remove(index);
            }
        };
        failingList.add(header("a"));
        for (int i = 0; i < 12; i++) {
            failingList.add(newClip(i + 1L, newInstant(2_000L - i), false, false));
        }
        failingList.add(header("b"));
        failingList.add(header("c"));
        Object failingAdapter = newAdapter(failingList, 12, 0);
        assertTrue(ClipboardHistoryRuntime.handleCustomTrim(failingAdapter));
        assertEquals(11, getInt(failingAdapter, "o"));
        assertEquals(1, getInt(failingAdapter, "refreshCount"));
    }

    @Test
    public void test18_8_4LoaderPruneAndTrimEndToEnd() throws Exception {
        ClipboardHistoryRuntime.setTargetClassNamesForTest(SPEC_18_8_4);

        // Loader test on fre/frf/frb/fsi/fsn.
        long base = 2_000_000L;
        List<Object> clips = new ArrayList<>();
        List<Object> expectedRecent = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            Object clip = newClip1884(i + 1L, newInstant(base - i * 1_000L), false, false);
            clips.add(clip);
            if (i < 10) {
                expectedRecent.add(clip);
            }
        }
        Object primaryOlder = newClip1884(12L, newInstant(base - 11_000L), false, false);
        clips.set(11, primaryOlder);
        Object pinned = newClip1884(50L, newInstant(base - 20_000L), true, false);
        Object special = newClip1884(60L, newInstant(base - 30_000L), false, true);
        clips.add(pinned);
        clips.add(special);
        setQueryItemsFor("fsi", clips);
        setStaticLong("fsn", "primaryTimestamp", base - 11_000L);

        Object resultObj = ClipboardHistoryRuntime.maybeBuildLoaderResult(newLoaderCallable1884());
        assertNotNull(resultObj);
        List<?> result = (List<?>) resultObj;
        assertEquals(Arrays.asList("0", Long.toString(base - 11_000L)),
                getStaticList("fsi", "recordedSelectionArgs"));
        assertEquals(0, result.indexOf(headerFor("frb", "a")));
        assertEquals(11, result.indexOf(headerFor("frb", "b")));
        assertEquals(13, result.indexOf(headerFor("frb", "c")));
        assertEquals(primaryOlder, result.get(1));
        assertEquals(expectedRecent.subList(0, 9), result.subList(2, 11));
        assertEquals(pinned, result.get(12));
        assertEquals(special, result.get(14));

        // Prune test on fsn/fsi (URI type 2, cleanup before delete, AtomicInteger recount).
        List<long[]> rows = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            rows.add(new long[] { i + 1L, 1_000_000L - i * 1_000L });
        }
        setStaticLong("fsn", "primaryTimestamp", 1_000_000L - 12 * 1_000L);
        FakeCursor cursor = new FakeCursor(rows);
        setStaticField("fsn", "nextCursor", cursor);
        Object handler = newDataHandler1884(false, 14);
        assertTrue(ClipboardHistoryRuntime.handleCustomPrune(handler));
        assertEquals(2, getStaticInt("fsi", "lastUriType"));
        assertEquals(-1L, getStaticLong("fsi", "lastUriId"));
        assertTrue(getStaticList("fsi", "deletedIds").isEmpty());
        assertTrue(ClipboardHistoryRuntime.handleCustomPruneForTest(
                handler, null, (ctx, uri) -> 11));
        assertTrue(cursor.closed);
        assertEquals(Arrays.asList(11L, 12L, 14L), getStaticList("fsi", "deletedIds"));
        assertEquals(
                Arrays.asList(
                        "query:0",
                        "cleanup:11",
                        "cleanup:12",
                        "cleanup:14",
                        "delete:11",
                        "delete:12",
                        "delete:14"),
                getStaticList("fsn", "events"));
        assertEquals(11, ((AtomicInteger) getField(handler, "f")).get());

        // Trim test on fse/jx/frb.
        List<Object> adapterItems = new ArrayList<>();
        adapterItems.add(headerFor("frb", "a"));
        for (int i = 0; i < 12; i++) {
            adapterItems.add(newClip1884(i + 1L, newInstant(10_000L - i * 100L), false, false));
        }
        adapterItems.add(headerFor("frb", "b"));
        adapterItems.add(newClip1884(200L, newInstant(5_000L), true, false));
        adapterItems.add(headerFor("frb", "c"));
        adapterItems.add(newClip1884(300L, newInstant(100L), false, true));

        Object adapter = newAdapter1884(adapterItems, 12, 1);
        assertTrue(ClipboardHistoryRuntime.handleCustomTrim(adapter));
        assertEquals(10, getInt(adapter, "o"));
        assertEquals(1, getInt(adapter, "p"));
        assertEquals(1, getInt(adapter, "z"));
        assertEquals(1, getInt(adapter, "refreshCount"));
        assertEquals(headerFor("frb", "b"), adapterItems.get(11));
        Field removedField = adapter.getClass().getSuperclass().getDeclaredField("removed");
        removedField.setAccessible(true);
        assertEquals(Arrays.asList(12, 11), removedField.get(adapter));
    }

    @Test
    public void testUnconfiguredMalformedAndMismatchedSpecsFailClosed() throws Exception {
        // Unconfigured (null / empty).
        for (String spec : new String[] { null, "", "only,two", "a,b,c,d,e,f" }) {
            ClipboardHistoryRuntime.setTargetClassNamesForTest(spec);
            assertFalse(ClipboardHistoryRuntime.handleCustomPrune(newDataHandler(false, 12)));
            assertNull(ClipboardHistoryRuntime.maybeBuildLoaderResult(newLoaderCallable()));
            List<Object> items = new ArrayList<>();
            items.add(header("a"));
            items.add(header("b"));
            items.add(header("c"));
            assertFalse(ClipboardHistoryRuntime.handleCustomTrim(newAdapter(items, 0, 0)));
        }

        // Configured for 18.8.4 but handed 18.8.3 instances.
        ClipboardHistoryRuntime.setTargetClassNamesForTest(SPEC_18_8_4);
        assertFalse(ClipboardHistoryRuntime.handleCustomPrune(newDataHandler(false, 12)));
        assertNull(ClipboardHistoryRuntime.maybeBuildLoaderResult(newLoaderCallable()));
        List<Object> items1883 = new ArrayList<>();
        items1883.add(header("a"));
        items1883.add(header("b"));
        items1883.add(header("c"));
        assertFalse(ClipboardHistoryRuntime.handleCustomTrim(newAdapter(items1883, 0, 0)));
        assertTrue(getStaticList("fsi", "deletedIds").isEmpty());
        assertTrue(getStaticList("fsg", "deletedIds").isEmpty());
    }

    @Test
    public void testRuntimeSourceDoesNotLogOrReadSensitiveText() throws Exception {
        File dir = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle.kts").isFile()) {
            dir = dir.getParentFile();
        }
        assertNotNull("Could not locate repository root", dir);
        File sourceFile = new File(
                dir,
                "extensions/gboard/src/main/java/app/morphe/extension/gboard/clipboard/ClipboardHistoryRuntime.java");
        String source = new String(Files.readAllBytes(sourceFile.toPath()), StandardCharsets.UTF_8);

        assertFalse("Clipboard runtime must not import android.util.Log",
                source.contains("android.util.Log"));
        assertFalse("Clipboard runtime must not call Log.*",
                source.contains("Log."));
        assertFalse("Clipboard runtime must not inspect clip model class frb",
                source.contains("\"frb\""));
        assertFalse("Clipboard runtime must not invoke sensitive-item method m()",
                source.contains("declaredMethod(clipClass, \"m\")"));
        assertFalse("Clipboard runtime must not access clip content field g",
                source.contains("declaredField(clipClass, \"g\")"));
        assertFalse("Clipboard runtime must not invoke clip text getter h()",
                source.contains("declaredMethod(clipClass, \"h\")"));
        assertFalse("Clipboard runtime must not invoke clip text getter i()",
                source.contains("declaredMethod(clipClass, \"i\")"));
        assertFalse("Clipboard runtime must not invoke clip text getter j()",
                source.contains("declaredMethod(clipClass, \"j\")"));
        assertFalse("Clipboard runtime must not persist to SharedPreferences",
                source.contains("SharedPreferences"));
    }

    private Object newLoaderCallable() throws Exception {
        Object owner = construct("frd", new Class<?>[] { Context.class }, context);
        return construct("frc", new Class<?>[] { Class.forName("frd") }, owner);
    }

    private Object newLoaderCallable1884() throws Exception {
        Object owner = construct("frf", new Class<?>[] { Context.class }, context);
        return construct("fre", new Class<?>[] { Class.forName("frf") }, owner);
    }

    private Object newDataHandler(boolean disabled, int count) throws Exception {
        return construct(
                "fsl",
                new Class<?>[] { Context.class, boolean.class, int.class },
                context,
                Boolean.valueOf(disabled),
                Integer.valueOf(count));
    }

    private Object newDataHandler1884(boolean disabled, int count) throws Exception {
        return construct(
                "fsn",
                new Class<?>[] { Context.class, boolean.class, int.class },
                context,
                Boolean.valueOf(disabled),
                Integer.valueOf(count));
    }

    private Object newAdapter(List<Object> items, int recent, int special) throws Exception {
        return construct(
                "fsc",
                new Class<?>[] { Context.class, List.class, int.class, int.class },
                context,
                items,
                Integer.valueOf(recent),
                Integer.valueOf(special));
    }

    private Object newAdapter1884(List<Object> items, int recent, int special) throws Exception {
        return construct(
                "fse",
                new Class<?>[] { Context.class, List.class, int.class, int.class },
                context,
                items,
                Integer.valueOf(recent),
                Integer.valueOf(special));
    }

    private Object newInstant(long epochMilli) throws Exception {
        return construct("FakeInstant", new Class<?>[] { long.class }, Long.valueOf(epochMilli));
    }

    private Object newClip(long id, Object timestamp, boolean pinned, boolean special) throws Exception {
        return construct(
                "fqz",
                new Class<?>[] { long.class, Object.class, boolean.class, boolean.class },
                Long.valueOf(id),
                timestamp,
                Boolean.valueOf(pinned),
                Boolean.valueOf(special));
    }

    private Object newClip1884(long id, Object timestamp, boolean pinned, boolean special) throws Exception {
        return construct(
                "frb",
                new Class<?>[] { long.class, Object.class, boolean.class, boolean.class },
                Long.valueOf(id),
                timestamp,
                Boolean.valueOf(pinned),
                Boolean.valueOf(special));
    }

    private Object header(String fieldName) throws Exception {
        return headerFor("fqz", fieldName);
    }

    private Object headerFor(String className, String fieldName) throws Exception {
        Field f = Class.forName(className).getDeclaredField(fieldName);
        f.setAccessible(true);
        return f.get(null);
    }

    private void setQueryItems(List<Object> clips) throws Exception {
        setQueryItemsFor("fsg", clips);
    }

    @SuppressWarnings("unchecked")
    private void setQueryItemsFor(String className, List<Object> clips) throws Exception {
        Field f = Class.forName(className).getDeclaredField("items");
        f.setAccessible(true);
        List<Object> list = (List<Object>) f.get(null);
        list.clear();
        list.addAll(clips);
    }

    private Object construct(String className, Class<?>[] params, Object... args) throws Exception {
        Constructor<?> ctor = Class.forName(className).getDeclaredConstructor(params);
        ctor.setAccessible(true);
        return ctor.newInstance(args);
    }

    private Object getField(Object owner, String name) throws Exception {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private int getInt(Object owner, String name) throws Exception {
        return ((Integer) getField(owner, name)).intValue();
    }

    private void setStaticLong(String cls, String name, long val) throws Exception {
        Field f = Class.forName(cls).getDeclaredField(name);
        f.setAccessible(true);
        f.setLong(null, val);
    }

    private void setStaticBoolean(String cls, String name, boolean val) throws Exception {
        Field f = Class.forName(cls).getDeclaredField(name);
        f.setAccessible(true);
        f.setBoolean(null, val);
    }

    private void setStaticField(String cls, String name, Object val) throws Exception {
        Field f = Class.forName(cls).getDeclaredField(name);
        f.setAccessible(true);
        f.set(null, val);
    }

    private int getStaticInt(String cls, String name) throws Exception {
        Field f = Class.forName(cls).getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(null);
    }

    private long getStaticLong(String cls, String name) throws Exception {
        Field f = Class.forName(cls).getDeclaredField(name);
        f.setAccessible(true);
        return f.getLong(null);
    }

    @SuppressWarnings("unchecked")
    private List<Object> getStaticList(String cls, String name) throws Exception {
        Field f = Class.forName(cls).getDeclaredField(name);
        f.setAccessible(true);
        return (List<Object>) f.get(null);
    }

    private int occurrences(List<?> items, Object target) {
        int count = 0;
        for (Object item : items) {
            if (item == target) {
                count++;
            }
        }
        return count;
    }

    private static final class FakeContext extends ContextWrapper {
        FakeContext() {
            super(null);
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }
    }

    private static final class FakeCursor implements Cursor {
        private final List<long[]> rows;
        private int position = -1;
        boolean closed;
        boolean failOnClose;

        FakeCursor(List<long[]> rows) {
            this.rows = rows;
        }

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public int getPosition() {
            return position;
        }

        @Override
        public boolean move(int offset) {
            return moveToPosition(position + offset);
        }

        @Override
        public boolean moveToPosition(int pos) {
            position = pos;
            return pos >= 0 && pos < rows.size();
        }

        @Override
        public boolean moveToFirst() {
            return moveToPosition(0);
        }

        @Override
        public boolean moveToLast() {
            return moveToPosition(rows.size() - 1);
        }

        @Override
        public boolean moveToNext() {
            return moveToPosition(position + 1);
        }

        @Override
        public boolean moveToPrevious() {
            return moveToPosition(position - 1);
        }

        @Override
        public boolean isFirst() {
            return position == 0 && !rows.isEmpty();
        }

        @Override
        public boolean isLast() {
            return position == rows.size() - 1 && !rows.isEmpty();
        }

        @Override
        public boolean isBeforeFirst() {
            return rows.isEmpty() || position < 0;
        }

        @Override
        public boolean isAfterLast() {
            return rows.isEmpty() || position >= rows.size();
        }

        @Override
        public int getColumnIndex(String columnName) {
            if ("_id".equals(columnName)) return 0;
            if ("timestamp".equals(columnName)) return 1;
            return -1;
        }

        @Override
        public int getColumnIndexOrThrow(String columnName) {
            int idx = getColumnIndex(columnName);
            if (idx < 0) throw new IllegalArgumentException("Unknown column: " + columnName);
            return idx;
        }

        @Override
        public String getColumnName(int columnIndex) {
            return columnIndex == 0 ? "_id" : "timestamp";
        }

        @Override
        public String[] getColumnNames() {
            return new String[] { "_id", "timestamp" };
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public byte[] getBlob(int columnIndex) {
            return new byte[0];
        }

        @Override
        public String getString(int columnIndex) {
            return Long.toString(getLong(columnIndex));
        }

        @Override
        public void copyStringToBuffer(int columnIndex, CharArrayBuffer buffer) {}

        @Override
        public short getShort(int columnIndex) {
            return (short) getLong(columnIndex);
        }

        @Override
        public int getInt(int columnIndex) {
            return (int) getLong(columnIndex);
        }

        @Override
        public long getLong(int columnIndex) {
            return rows.get(position)[columnIndex];
        }

        @Override
        public float getFloat(int columnIndex) {
            return getLong(columnIndex);
        }

        @Override
        public double getDouble(int columnIndex) {
            return getLong(columnIndex);
        }

        @Override
        public int getType(int columnIndex) {
            return Cursor.FIELD_TYPE_INTEGER;
        }

        @Override
        public boolean isNull(int columnIndex) {
            return false;
        }

        @Override
        public void deactivate() {}

        @Override
        public boolean requery() {
            return false;
        }

        @Override
        public void close() {
            closed = true;
            if (failOnClose) {
                throw new IllegalStateException("cursor close failed");
            }
        }

        @Override
        public boolean isClosed() {
            return closed;
        }

        @Override
        public void registerContentObserver(ContentObserver observer) {}

        @Override
        public void unregisterContentObserver(ContentObserver observer) {}

        @Override
        public void registerDataSetObserver(DataSetObserver observer) {}

        @Override
        public void unregisterDataSetObserver(DataSetObserver observer) {}

        @Override
        public void setNotificationUri(ContentResolver cr, Uri uri) {}

        @Override
        public Uri getNotificationUri() {
            return null;
        }

        @Override
        public boolean getWantsAllOnMoveCalls() {
            return false;
        }

        @Override
        public void setExtras(Bundle extras) {}

        @Override
        public Bundle getExtras() {
            return Bundle.EMPTY;
        }

        @Override
        public Bundle respond(Bundle extras) {
            return Bundle.EMPTY;
        }
    }
}
