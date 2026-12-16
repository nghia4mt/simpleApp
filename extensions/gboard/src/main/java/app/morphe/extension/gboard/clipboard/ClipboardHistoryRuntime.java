package app.morphe.extension.gboard.clipboard;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import app.morphe.extension.gboard.settings.GboardSettings;

/**
 * Keeps the most recent N unpinned clipboard items (default 10) indefinitely without Gboard's
 * 1-hour auto-expiry, while preserving all pinned and special items.
 *
 * Adapted from Gboard-patches (Gboard 18.8.3.1022711984-release-arm64-v8a) and GBrams.
 */
@SuppressWarnings("unchecked")
public final class ClipboardHistoryRuntime {
    private static final String SELECTION_ALL_RECENT_PINNED_SPECIAL =
            "((item_type & 1) = 0 AND (item_type & 2) = 0 AND timestamp >= ?)"
                    + " OR ((item_type & 1) != 0)"
                    + " OR ((item_type & 1) = 0 AND (item_type & 2) != 0)";
    private static final String SELECTION_TIMESTAMP_EQUALS = "timestamp = ?";
    private static final String SORT_TIMESTAMP_DESC = "timestamp DESC";
    private static final String[] COUNT_PROJECTION = new String[] { "_id" };

    private static final Map<ClassLoader, Handles> HANDLES_BY_LOADER =
            Collections.synchronizedMap(new WeakHashMap<ClassLoader, Handles>());

    private ClipboardHistoryRuntime() {}

    /**
     * Hook entry for Gboard's clipboard DB prune method (Lfsl;->h()V).
     * Returns true when custom retention handled the prune (skipping stock 1-hour expiry).
     */
    public static boolean handleCustomPrune(@Nullable Object dataHandler) {
        if (dataHandler == null) return false;
        try {
            Handles h = resolveHandles(dataHandler.getClass().getClassLoader());
            Context ctx = (Context) h.dataHandlerContextField.get(dataHandler);
            if (ctx == null) return false;
            if (!GboardSettings.isClipboardKeepEnabled(ctx)) {
                return false;
            }
            if (h.dataHandlerDisabledField.getBoolean(dataHandler)) {
                return true;
            }

            Uri clipboardUri = (Uri) h.createClipboardUriMethod.invoke(null, ctx, 0, -1L);
            if (clipboardUri == null) {
                return true;
            }

            int maxRecent = GboardSettings.getClipboardMaxCount(ctx);
            long primaryTs = readPrimaryTimestamp(h, ctx);
            List<Long> overflowIds = new ArrayList<>();

            Cursor cursor = null;
            try {
                cursor = (Cursor) h.dataHandlerQueryByItemTypeMethod.invoke(dataHandler, clipboardUri, 0);
                if (cursor != null && !cursor.isClosed() && cursor.getCount() > 0) {
                    int idCol = cursor.getColumnIndexOrThrow("_id");
                    int tsCol = cursor.getColumnIndexOrThrow("timestamp");
                    cursor.moveToFirst();
                    int kept = 0;
                    while (!cursor.isAfterLast()) {
                        long ts = cursor.getLong(tsCol);
                        if (shouldKeepUnpinnedRow(kept, maxRecent, ts, primaryTs)) {
                            kept++;
                        } else {
                            try {
                                h.dataHandlerCleanupCursorMethod.invoke(dataHandler, cursor);
                            } catch (Throwable ignored) {}
                            overflowIds.add(cursor.getLong(idCol));
                        }
                        cursor.moveToNext();
                    }
                }
            } finally {
                closeQuietly(cursor);
            }

            if (!overflowIds.isEmpty()) {
                h.deleteClipsMethod.invoke(null, ctx, overflowIds);
            }

            int totalAfter = queryCount(ctx, clipboardUri);
            Object countField = h.dataHandlerCountField.get(dataHandler);
            if (countField instanceof AtomicInteger) {
                ((AtomicInteger) countField).set(totalAfter);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Hook entry for Gboard's clipboard loader callable (Lfrc;->call()Ljava/lang/Object;).
     * Returns an ArrayList of clipboard items with no 1-hour expiry cutoff, keeping up to N recent
     * items (default 10) plus all pinned and special items; or null to fall back to stock Gboard.
     */
    @Nullable
    public static Object maybeBuildLoaderResult(@Nullable Object loaderCallable) {
        if (loaderCallable == null) return null;
        try {
            Handles h = resolveHandles(loaderCallable.getClass().getClassLoader());
            Object owner = h.loaderCallableOwnerField.get(loaderCallable);
            if (owner == null) return null;
            Context ctx = (Context) h.loaderContextField.get(owner);
            if (ctx == null) return null;
            if (!GboardSettings.isClipboardKeepEnabled(ctx)) {
                return null;
            }

            int maxRecent = GboardSettings.getClipboardMaxCount(ctx);
            // cutoff = 0L disables the stock 1-hour TTL filter so recent clips never auto-expire
            List<Object> allClips = (List<Object>) h.queryClipsMethod.invoke(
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
                    if (clip == null || clip == h.recentHeader || clip == h.pinnedHeader || clip == h.specialHeader) {
                        continue;
                    }
                    if (Boolean.TRUE.equals(h.clipIsPinnedMethod.invoke(clip))) {
                        pinned.add(clip);
                    } else if (Boolean.TRUE.equals(h.clipIsSpecialMethod.invoke(clip))) {
                        special.add(clip);
                    } else if (recent.size() < maxRecent) {
                        recent.add(clip);
                    }
                }
            }

            // Ensure current primary clip is visible in recent if not pinned/special
            long primaryTs = readPrimaryTimestamp(h, ctx);
            if (primaryTs > 0L && !containsTimestamp(h, recent, primaryTs)) {
                List<Object> primaryMatches = (List<Object>) h.queryClipsMethod.invoke(
                        null,
                        ctx,
                        SELECTION_TIMESTAMP_EQUALS,
                        new String[] { Long.toString(primaryTs) },
                        null);
                if (primaryMatches != null) {
                    for (Object clip : primaryMatches) {
                        if (clip != null
                                && !Boolean.TRUE.equals(h.clipIsPinnedMethod.invoke(clip))
                                && !Boolean.TRUE.equals(h.clipIsSpecialMethod.invoke(clip))) {
                            recent.add(0, clip);
                            while (recent.size() > maxRecent) {
                                recent.remove(recent.size() - 1);
                            }
                            break;
                        }
                    }
                }
            }

            ArrayList<Object> result = new ArrayList<>(3 + recent.size() + pinned.size() + special.size());
            result.add(h.recentHeader);
            result.addAll(recent);
            result.add(h.pinnedHeader);
            result.addAll(pinned);
            result.add(h.specialHeader);
            result.addAll(special);
            return result;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Pure retention predicate exposed for unit testing. */
    public static boolean shouldKeepUnpinnedRow(int keptSoFar, int maxRecent, long rowTimestamp, long primaryTimestamp) {
        if (keptSoFar < maxRecent) return true;
        return primaryTimestamp > 0L && rowTimestamp == primaryTimestamp;
    }

    private static long readPrimaryTimestamp(Handles h, Context ctx) {
        try {
            Object val = h.primaryTimestampReadMethod.invoke(null, ctx);
            return val instanceof Number ? ((Number) val).longValue() : -1L;
        } catch (Throwable ignored) {
            return -1L;
        }
    }

    private static boolean containsTimestamp(Handles h, List<Object> clips, long ts) throws Throwable {
        for (Object clip : clips) {
            if (h.clipTimestampField.getLong(clip) == ts) {
                return true;
            }
        }
        return false;
    }

    private static int queryCount(Context ctx, Uri uri) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri, COUNT_PROJECTION, null, null, null);
            return c != null ? c.getCount() : 0;
        } catch (Throwable ignored) {
            return 0;
        } finally {
            closeQuietly(c);
        }
    }

    private static void closeQuietly(@Nullable Cursor c) {
        if (c != null) {
            try {
                c.close();
            } catch (Throwable ignored) {}
        }
    }

    private static Handles resolveHandles(ClassLoader loader) throws Throwable {
        synchronized (HANDLES_BY_LOADER) {
            Handles cached = HANDLES_BY_LOADER.get(loader);
            if (cached != null) return cached;
            Handles built = new Handles(loader);
            HANDLES_BY_LOADER.put(loader, built);
            return built;
        }
    }

    private static final class Handles {
        final Field loaderCallableOwnerField;
        final Field loaderContextField;
        final Field dataHandlerContextField;
        final Field dataHandlerDisabledField;
        final Field dataHandlerCountField;
        final Field clipTimestampField;
        final Method clipIsPinnedMethod;
        final Method clipIsSpecialMethod;
        final Method queryClipsMethod;
        final Method createClipboardUriMethod;
        final Method deleteClipsMethod;
        final Method primaryTimestampReadMethod;
        final Method dataHandlerQueryByItemTypeMethod;
        final Method dataHandlerCleanupCursorMethod;
        final Object recentHeader;
        final Object pinnedHeader;
        final Object specialHeader;

        Handles(ClassLoader cl) throws Throwable {
            Class<?> loaderCallableClass = Class.forName("frc", false, cl);
            Class<?> loaderClass = Class.forName("frd", false, cl);
            Class<?> dataHandlerClass = Class.forName("fsl", false, cl);
            Class<?> clipClass = Class.forName("fqz", false, cl);
            Class<?> queryUtilsClass = Class.forName("fsg", false, cl);

            loaderCallableOwnerField = field(loaderCallableClass, "a");
            loaderContextField = field(loaderClass, "b");
            dataHandlerContextField = field(dataHandlerClass, "b");
            dataHandlerDisabledField = field(dataHandlerClass, "e");
            dataHandlerCountField = field(dataHandlerClass, "f");
            clipTimestampField = field(clipClass, "e");

            clipIsPinnedMethod = method(clipClass, "n");
            clipIsSpecialMethod = method(clipClass, "o");
            queryClipsMethod = method(queryUtilsClass, "j",
                    Context.class, String.class, String[].class, String.class);
            createClipboardUriMethod = method(queryUtilsClass, "d",
                    Context.class, int.class, long.class);
            deleteClipsMethod = method(queryUtilsClass, "h",
                    Context.class, List.class);
            primaryTimestampReadMethod = method(dataHandlerClass, "a", Context.class);
            dataHandlerQueryByItemTypeMethod = method(dataHandlerClass, "A", Uri.class, int.class);
            dataHandlerCleanupCursorMethod = method(dataHandlerClass, "B", Cursor.class);

            recentHeader = field(clipClass, "a").get(null);
            pinnedHeader = field(clipClass, "b").get(null);
            specialHeader = field(clipClass, "c").get(null);
        }

        private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        }

        private static Method method(Class<?> owner, String name, Class<?>... params) throws NoSuchMethodException {
            Method m = owner.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        }
    }
}
