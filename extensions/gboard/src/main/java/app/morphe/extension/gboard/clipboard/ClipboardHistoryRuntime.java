package app.morphe.extension.gboard.clipboard;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Disables Gboard's time-based auto-deletion of unpinned clipboard items and retains the
 * {@link #MAX_RECENT_ITEMS} most recent unpinned items while preserving all pinned and special
 * items.
 *
 * Target structure and prune/loader/trim flow adapted from jasonwu1994/Gboard-patches (GPL-3.0)
 * for Gboard 18.8.3.1022711984-release-arm64-v8a.
 *
 * Privacy notes: never logs, never persists externally, and never reads clipboard text content
 * or sensitive-item flags so Gboard's native sensitive-content protections remain intact.
 */
@SuppressWarnings("unchecked")
public final class ClipboardHistoryRuntime {
    public static final int MAX_RECENT_ITEMS = 10;

    private static final int CLIPBOARD_URI_TYPE_ALL = 2;
    private static final String SELECTION_ALL_RECENT_PINNED_SPECIAL =
            "((item_type & 1) = 0 AND (item_type & 2) = 0 AND timestamp >= ?)"
                    + " OR ((item_type & 1) != 0)"
                    + " OR ((item_type & 1) = 0 AND (item_type & 2) != 0)";
    private static final String SELECTION_TIMESTAMP_EQUALS = "timestamp = ?";
    private static final String SORT_TIMESTAMP_DESC = "timestamp DESC";
    private static final String[] COUNT_PROJECTION = new String[] { "_id" };

    private static final Map<ClassLoader, Handles> HANDLES_BY_LOADER =
            Collections.synchronizedMap(new WeakHashMap<ClassLoader, Handles>());

    interface RecentPredicate {
        boolean isRecent(@NonNull Object clip) throws Throwable;
    }

    interface IndexRemover {
        void notifyRemoved(int index) throws Throwable;
    }

    interface Refresher {
        void recount() throws Throwable;
    }

    interface TotalCountReader {
        int readCount(@NonNull Context context, @Nullable Uri clipboardUri);
    }

    private ClipboardHistoryRuntime() {}

    /**
     * Hook entry for Gboard's clipboard DB prune method ({@code Lfsl;->h()V}).
     * Returns {@code true} when this runtime owns the prune (including on failure) so Gboard's
     * destructive stock prune never runs.
     */
    public static boolean handleCustomPrune(@Nullable Object dataHandler) {
        if (dataHandler == null) {
            return false;
        }
        Handles handles;
        try {
            handles = resolveHandles(dataHandler.getClass().getClassLoader());
        } catch (Throwable ignored) {
            return false;
        }
        if (!handles.dataHandlerClass.isInstance(dataHandler)) {
            return false;
        }
        try {
            Object rawCtx = handles.dataHandlerContextField.get(dataHandler);
            if (!(rawCtx instanceof Context)) {
                return true;
            }
            Context ctx = (Context) rawCtx;
            if (handles.dataHandlerDisabledField.getBoolean(dataHandler)) {
                return true;
            }
            Object rawUri = handles.createClipboardUriMethod.invoke(
                    null, ctx, Integer.valueOf(CLIPBOARD_URI_TYPE_ALL), Long.valueOf(-1L));
            if (!(rawUri instanceof Uri)) {
                return true;
            }
            return pruneWithResolvedUri(handles, dataHandler, ctx, (Uri) rawUri, null);
        } catch (Throwable ignored) {
            // Never fall back to destructive stock prune on failure.
            return true;
        }
    }

    static boolean handleCustomPruneForTest(
            @Nullable Object dataHandler,
            @Nullable Uri uriOverride,
            @Nullable TotalCountReader countReader) {
        if (dataHandler == null) {
            return false;
        }
        Handles handles;
        try {
            handles = resolveHandles(dataHandler.getClass().getClassLoader());
        } catch (Throwable ignored) {
            return false;
        }
        if (!handles.dataHandlerClass.isInstance(dataHandler)) {
            return false;
        }
        try {
            Object rawCtx = handles.dataHandlerContextField.get(dataHandler);
            if (!(rawCtx instanceof Context)) {
                return true;
            }
            Context ctx = (Context) rawCtx;
            if (handles.dataHandlerDisabledField.getBoolean(dataHandler)) {
                return true;
            }
            return pruneWithResolvedUri(handles, dataHandler, ctx, uriOverride, countReader);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean pruneWithResolvedUri(
            @NonNull Handles handles,
            @NonNull Object dataHandler,
            @NonNull Context ctx,
            @Nullable Uri clipboardUri,
            @Nullable TotalCountReader countReader) throws Throwable {
        long primaryTs = readPrimaryTimestamp(handles, ctx);
        List<Long> overflowIds = new ArrayList<>();

        try (Cursor cursor = queryByItemType(handles, dataHandler, clipboardUri, 0)) {
            if (cursor == null || cursor.isClosed()) {
                return true;
            }
            if (cursor.getCount() > MAX_RECENT_ITEMS) {
                int idCol = cursor.getColumnIndexOrThrow("_id");
                int tsCol = cursor.getColumnIndexOrThrow("timestamp");
                cursor.moveToFirst();
                int kept = 0;
                while (!cursor.isAfterLast()) {
                    long ts = cursor.getLong(tsCol);
                    if (shouldKeepUnpinnedRow(kept, MAX_RECENT_ITEMS, ts, primaryTs)) {
                        kept++;
                    } else {
                        // Do not catch cleanup failures: abort before deleting any row.
                        handles.dataHandlerCleanupCursorMethod.invoke(dataHandler, cursor);
                        overflowIds.add(Long.valueOf(cursor.getLong(idCol)));
                    }
                    cursor.moveToNext();
                }
            }
        }

        if (!overflowIds.isEmpty()) {
            handles.deleteClipsMethod.invoke(null, ctx, overflowIds);
        }

        int totalAfter = countReader != null
                ? countReader.readCount(ctx, clipboardUri)
                : queryTotalCount(ctx, clipboardUri);
        if (totalAfter >= 0) {
            Object countField = handles.dataHandlerCountField.get(dataHandler);
            if (countField instanceof AtomicInteger) {
                ((AtomicInteger) countField).set(totalAfter);
            }
        }
        return true;
    }

    /**
     * Hook entry for Gboard's clipboard loader callable ({@code Lfrc;->call()Ljava/lang/Object;}).
     * Returns an {@link ArrayList} of clipboard items with cutoff {@code 0} (no time expiry),
     * keeping up to {@link #MAX_RECENT_ITEMS} recent unpinned items plus all pinned and special
     * items; returns {@code null} to safely fall back to Gboard's stock loader on error.
     */
    @Nullable
    public static Object maybeBuildLoaderResult(@Nullable Object loaderCallable) {
        if (loaderCallable == null) {
            return null;
        }
        try {
            Handles handles = resolveHandles(loaderCallable.getClass().getClassLoader());
            if (!handles.loaderCallableClass.isInstance(loaderCallable)) {
                return null;
            }
            Object owner = handles.loaderCallableOwnerField.get(loaderCallable);
            if (owner == null || !handles.loaderOwnerClass.isInstance(owner)) {
                return null;
            }
            Object rawCtx = handles.loaderContextField.get(owner);
            if (!(rawCtx instanceof Context)) {
                return null;
            }
            Context ctx = (Context) rawCtx;

            List<Object> allClips = (List<Object>) handles.queryClipsMethod.invoke(
                    null,
                    ctx,
                    SELECTION_ALL_RECENT_PINNED_SPECIAL,
                    new String[] { "0" },
                    SORT_TIMESTAMP_DESC);

            List<Object> recent = new ArrayList<>();
            List<Object> pinned = new ArrayList<>();
            List<Object> special = new ArrayList<>();
            if (allClips != null) {
                for (Object clip : allClips) {
                    if (isNullOrHeader(handles, clip)) {
                        continue;
                    }
                    if (isPinned(handles, clip)) {
                        pinned.add(clip);
                    } else if (isSpecial(handles, clip)) {
                        special.add(clip);
                    } else if (recent.size() < MAX_RECENT_ITEMS) {
                        recent.add(clip);
                    }
                }
            }

            long primaryTs = readPrimaryTimestamp(handles, ctx);
            if (primaryTs > 0L
                    && !containsTimestamp(handles, recent, primaryTs)
                    && !containsTimestamp(handles, pinned, primaryTs)
                    && !containsTimestamp(handles, special, primaryTs)) {
                List<Object> primaryMatches = (List<Object>) handles.queryClipsMethod.invoke(
                        null,
                        ctx,
                        SELECTION_TIMESTAMP_EQUALS,
                        new String[] { Long.toString(primaryTs) },
                        null);
                if (primaryMatches != null) {
                    for (Object clip : primaryMatches) {
                        if (!isNullOrHeader(handles, clip)
                                && !isPinned(handles, clip)
                                && !isSpecial(handles, clip)) {
                            recent.add(0, clip);
                            while (recent.size() > MAX_RECENT_ITEMS) {
                                recent.remove(recent.size() - 1);
                            }
                            break;
                        }
                    }
                }
            }

            ArrayList<Object> result = new ArrayList<>(3 + recent.size() + pinned.size() + special.size());
            result.add(handles.recentHeader);
            result.addAll(recent);
            result.add(handles.pinnedHeader);
            result.addAll(pinned);
            result.add(handles.specialHeader);
            result.addAll(special);
            return result;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Hook entry for Gboard's clipboard RecyclerView adapter trim method ({@code Lfsc;->F()V}).
     * Trims only validated trailing unpinned items beyond {@link #MAX_RECENT_ITEMS}, leaving
     * pinned and special sections intact. Returns {@code true} when owned (including on failure)
     * so stock trim never deletes headers or hits negative indices.
     */
    public static boolean handleCustomTrim(@Nullable Object adapter) {
        if (adapter == null) {
            return false;
        }
        final Handles handles;
        try {
            handles = resolveHandles(adapter.getClass().getClassLoader());
        } catch (Throwable ignored) {
            return false;
        }
        if (!handles.adapterClass.isInstance(adapter)) {
            return false;
        }
        try {
            Object rawItems = handles.adapterItemsField.get(adapter);
            if (!(rawItems instanceof List<?>)) {
                return true;
            }
            List<?> items = (List<?>) rawItems;
            int recentCount = handles.adapterRecentCountField.getInt(adapter);
            trimRecentItems(
                    items,
                    recentCount,
                    MAX_RECENT_ITEMS,
                    handles.recentHeader,
                    handles.pinnedHeader,
                    handles.specialHeader,
                    new RecentPredicate() {
                        @Override
                        public boolean isRecent(@NonNull Object clip) throws Throwable {
                            return !isPinned(handles, clip) && !isSpecial(handles, clip);
                        }
                    },
                    new IndexRemover() {
                        @Override
                        public void notifyRemoved(int index) throws Throwable {
                            handles.adapterNotifyItemRemovedMethod.invoke(
                                    adapter, Integer.valueOf(index));
                        }
                    },
                    new Refresher() {
                        @Override
                        public void recount() throws Throwable {
                            handles.adapterRefreshMethod.invoke(adapter);
                        }
                    });
        } catch (Throwable ignored) {
            // Never fall back to stock trim after a validation or partial removal failure.
        }
        return true;
    }

    /** Pure retention predicate exposed for unit testing. */
    public static boolean shouldKeepUnpinnedRow(
            int keptSoFar,
            int maxRecent,
            long rowTimestamp,
            long primaryTimestamp) {
        if (maxRecent < 0) {
            return true;
        }
        if (keptSoFar < maxRecent) {
            return true;
        }
        return primaryTimestamp > 0L && rowTimestamp == primaryTimestamp;
    }

    /** Returns the effective maximum number of recent unpinned items to retain. */
    public static int recentLimit(int recentCount, int maxRecent) {
        if (recentCount <= 0) {
            return 0;
        }
        if (maxRecent < 0) {
            return recentCount;
        }
        return Math.min(recentCount, maxRecent);
    }

    /** Converts a {@link Number} or {@code Instant}-like timestamp object to epoch milliseconds. */
    public static long timestampToEpochMillis(@Nullable Object value) throws Throwable {
        if (value == null) {
            throw new IllegalStateException("Clipboard timestamp is null");
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        Method toEpochMilli;
        try {
            toEpochMilli = value.getClass().getMethod("toEpochMilli");
        } catch (NoSuchMethodException ignored) {
            toEpochMilli = value.getClass().getDeclaredMethod("toEpochMilli");
        }
        toEpochMilli.setAccessible(true);
        Object result = toEpochMilli.invoke(value);
        if (result instanceof Number) {
            return ((Number) result).longValue();
        }
        throw new IllegalStateException("Clipboard timestamp is not epoch-millis compatible");
    }

    /**
     * Validates section headers and the trailing unpinned slice before removing any excess items
     * from the live adapter list. Always invokes {@code refresh.recount()} once mutation starts.
     */
    static void trimRecentItems(
            @Nullable List<?> items,
            int recentCount,
            int maxRecent,
            @Nullable Object recentHeader,
            @Nullable Object pinnedHeader,
            @Nullable Object specialHeader,
            @NonNull RecentPredicate check,
            @NonNull IndexRemover removal,
            @NonNull Refresher refresh) throws Throwable {
        int keep = recentLimit(recentCount, maxRecent);
        if (keep >= recentCount
                || items == null
                || recentCount <= 0
                || recentCount > items.size() - 3
                || items.get(0) != recentHeader
                || items.indexOf(pinnedHeader) != recentCount + 1
                || items.indexOf(specialHeader) <= recentCount + 1) {
            return;
        }
        for (int index = recentCount; index > keep; index--) {
            Object clip = items.get(index);
            if (clip == null
                    || clip == recentHeader
                    || clip == pinnedHeader
                    || clip == specialHeader
                    || !check.isRecent(clip)) {
                return;
            }
        }
        try {
            for (int index = recentCount; index > keep; index--) {
                items.remove(index);
                removal.notifyRemoved(index);
            }
        } finally {
            refresh.recount();
        }
    }

    static void clearHandlesCacheForTest() {
        HANDLES_BY_LOADER.clear();
    }

    private static boolean isNullOrHeader(@NonNull Handles handles, @Nullable Object clip) {
        return clip == null
                || clip == handles.recentHeader
                || clip == handles.pinnedHeader
                || clip == handles.specialHeader;
    }

    private static boolean isPinned(@NonNull Handles handles, @NonNull Object clip) throws Throwable {
        return Boolean.TRUE.equals(handles.clipIsPinnedMethod.invoke(clip));
    }

    private static boolean isSpecial(@NonNull Handles handles, @NonNull Object clip) throws Throwable {
        return Boolean.TRUE.equals(handles.clipIsSpecialMethod.invoke(clip));
    }

    private static long readPrimaryTimestamp(@NonNull Handles handles, @NonNull Context ctx) {
        try {
            Object val = handles.primaryTimestampReadMethod.invoke(null, ctx);
            return val instanceof Number ? ((Number) val).longValue() : -1L;
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    private static boolean containsTimestamp(
            @NonNull Handles handles,
            @NonNull List<Object> clips,
            long ts) throws Throwable {
        for (Object clip : clips) {
            if (timestampToEpochMillis(handles.clipTimestampField.get(clip)) == ts) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static Cursor queryByItemType(
            @NonNull Handles handles,
            @NonNull Object dataHandler,
            @Nullable Uri clipboardUri,
            int itemType) throws Throwable {
        Object result = handles.dataHandlerQueryByItemTypeMethod.invoke(
                dataHandler, clipboardUri, Integer.valueOf(itemType));
        return result instanceof Cursor ? (Cursor) result : null;
    }

    private static int queryTotalCount(@NonNull Context ctx, @Nullable Uri uri) {
        if (uri == null) {
            return -1;
        }
        try (Cursor c = ctx.getContentResolver().query(uri, COUNT_PROJECTION, null, null, null)) {
            if (c == null || c.isClosed()) {
                return -1;
            }
            return c.getCount();
        } catch (Throwable ignored) {
            return -1;
        }
    }

    @NonNull
    private static Handles resolveHandles(@Nullable ClassLoader loader) throws Throwable {
        ClassLoader key = loader != null ? loader : ClipboardHistoryRuntime.class.getClassLoader();
        synchronized (HANDLES_BY_LOADER) {
            Handles cached = HANDLES_BY_LOADER.get(key);
            if (cached != null) {
                return cached;
            }
            Handles built = new Handles(key);
            HANDLES_BY_LOADER.put(key, built);
            return built;
        }
    }

    private static final class Handles {
        final Class<?> loaderCallableClass;
        final Class<?> loaderOwnerClass;
        final Class<?> dataHandlerClass;
        final Class<?> adapterClass;

        final Field loaderCallableOwnerField;
        final Field loaderContextField;
        final Field dataHandlerContextField;
        final Field dataHandlerDisabledField;
        final Field dataHandlerCountField;
        final Field adapterItemsField;
        final Field adapterRecentCountField;
        final Field clipTimestampField;

        final Method clipIsPinnedMethod;
        final Method clipIsSpecialMethod;
        final Method queryClipsMethod;
        final Method createClipboardUriMethod;
        final Method deleteClipsMethod;
        final Method primaryTimestampReadMethod;
        final Method dataHandlerQueryByItemTypeMethod;
        final Method dataHandlerCleanupCursorMethod;
        final Method adapterNotifyItemRemovedMethod;
        final Method adapterRefreshMethod;

        final Object recentHeader;
        final Object pinnedHeader;
        final Object specialHeader;

        Handles(ClassLoader cl) throws Throwable {
            loaderCallableClass = Class.forName("frc", false, cl);
            loaderOwnerClass = Class.forName("frd", false, cl);
            dataHandlerClass = Class.forName("fsl", false, cl);
            adapterClass = Class.forName("fsc", false, cl);
            Class<?> clipClass = Class.forName("fqz", false, cl);
            Class<?> queryUtilsClass = Class.forName("fsg", false, cl);

            loaderCallableOwnerField = declaredField(loaderCallableClass, "a");
            loaderContextField = declaredField(loaderOwnerClass, "b");
            dataHandlerContextField = declaredField(dataHandlerClass, "b");
            dataHandlerDisabledField = declaredField(dataHandlerClass, "e");
            dataHandlerCountField = declaredField(dataHandlerClass, "f");
            adapterItemsField = declaredField(adapterClass, "n");
            adapterRecentCountField = declaredField(adapterClass, "o");
            clipTimestampField = declaredField(clipClass, "e");

            clipIsPinnedMethod = declaredMethod(clipClass, "n");
            clipIsSpecialMethod = declaredMethod(clipClass, "o");
            queryClipsMethod = declaredMethod(
                    queryUtilsClass,
                    "j",
                    Context.class,
                    String.class,
                    String[].class,
                    String.class);
            createClipboardUriMethod = declaredMethod(
                    queryUtilsClass,
                    "d",
                    Context.class,
                    int.class,
                    long.class);
            deleteClipsMethod = declaredMethod(
                    queryUtilsClass,
                    "h",
                    Context.class,
                    List.class);
            primaryTimestampReadMethod = declaredMethod(dataHandlerClass, "a", Context.class);
            dataHandlerQueryByItemTypeMethod = declaredMethod(
                    dataHandlerClass, "A", Uri.class, int.class);
            dataHandlerCleanupCursorMethod = declaredMethod(dataHandlerClass, "B", Cursor.class);
            adapterNotifyItemRemovedMethod = findSuperMethod(adapterClass, "n", int.class);
            adapterRefreshMethod = declaredMethod(adapterClass, "R");

            recentHeader = declaredField(clipClass, "a").get(null);
            pinnedHeader = declaredField(clipClass, "b").get(null);
            specialHeader = declaredField(clipClass, "c").get(null);
        }

        private static Field declaredField(Class<?> owner, String name)
                throws NoSuchFieldException {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        }

        private static Method declaredMethod(Class<?> owner, String name, Class<?>... params)
                throws NoSuchMethodException {
            Method m = owner.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        }

        private static Method findSuperMethod(Class<?> start, String name, Class<?>... params)
                throws NoSuchMethodException {
            Class<?> cursor = start.getSuperclass();
            while (cursor != null) {
                try {
                    Method m = cursor.getDeclaredMethod(name, params);
                    m.setAccessible(true);
                    return m;
                } catch (NoSuchMethodException ignored) {
                    cursor = cursor.getSuperclass();
                }
            }
            throw new NoSuchMethodException(
                    "Could not find " + name + " in superclass hierarchy of " + start.getName());
        }
    }
}
