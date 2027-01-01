import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

class FakeInstant {
    private final long epochMilli;

    FakeInstant(long epochMilli) {
        this.epochMilli = epochMilli;
    }

    public long toEpochMilli() {
        return epochMilli;
    }
}

class frc {
    public final frd a;

    frc(frd owner) {
        a = owner;
    }

    public Object call() {
        return null;
    }
}

class frd {
    public final Context b;

    frd(Context context) {
        b = context;
    }
}

class fsl {
    static long primaryTimestamp;
    static long cleanupFailureId = Long.MIN_VALUE;
    static Cursor nextCursor;
    static boolean failQuery;
    static final List<String> events = new ArrayList<>();

    public final Context b;
    public final boolean e;
    public final AtomicInteger f;

    fsl(Context context, boolean disabled, int count) {
        b = context;
        e = disabled;
        f = new AtomicInteger(count);
    }

    public static long a(Context context) {
        return primaryTimestamp;
    }

    private Cursor A(Uri uri, int itemType) {
        events.add("query:" + itemType);
        if (failQuery) {
            throw new IllegalStateException("query failed");
        }
        return nextCursor;
    }

    private void B(Cursor cursor) {
        long id = cursor.getLong(cursor.getColumnIndexOrThrow("_id"));
        if (id == cleanupFailureId) {
            events.add("cleanup-failed:" + id);
            throw new IllegalStateException("cleanup failed for " + id);
        }
        events.add("cleanup:" + id);
    }

    public void h() {}
}

class jx {
    public final List<Integer> removed = new ArrayList<>();

    public void n(int position) {
        removed.add(Integer.valueOf(position));
    }
}

class fsc extends jx {
    public final Context e;
    public final List<Object> n;
    public int o;
    public int p;
    public int z;
    public int refreshCount;

    fsc(Context context, List<Object> items, int recentCount, int specialCount) {
        e = context;
        n = items;
        o = recentCount;
        z = specialCount;
    }

    public void F() {}

    private void R() {
        refreshCount++;
        int recent = n.indexOf(fqz.a);
        int pinned = n.indexOf(fqz.b);
        int special = n.indexOf(fqz.c);
        if (recent < 0 || pinned < recent || special < pinned) {
            return;
        }
        o = pinned - recent - 1;
        p = special - pinned - 1;
        z = n.size() - special - 1;
    }
}

class fqz {
    public static final fqz a = new fqz(-1L, new FakeInstant(0L), false, false);
    public static final fqz b = new fqz(-2L, new FakeInstant(0L), false, false);
    public static final fqz c = new fqz(-3L, new FakeInstant(0L), false, true);

    public final long d;
    public final Object e;
    private final boolean pinned;
    private final boolean special;

    fqz(long id, Object timestamp, boolean isPinned, boolean isSpecial) {
        d = id;
        e = timestamp;
        pinned = isPinned;
        special = isSpecial;
    }

    public boolean n() {
        return pinned;
    }

    public boolean o() {
        return special;
    }
}

class fsg {
    static final List<Object> items = new ArrayList<>();
    static final List<Long> deletedIds = new ArrayList<>();
    static final List<String> recordedSelections = new ArrayList<>();
    static final List<String> recordedSelectionArgs = new ArrayList<>();
    static int lastUriType = -1;
    static long lastUriId = Long.MIN_VALUE;
    static Uri nextUri;
    static boolean failQuery;

    public static Uri d(Context context, int type, long id) {
        lastUriType = type;
        lastUriId = id;
        return nextUri;
    }

    public static List<Object> j(
            Context context,
            String selection,
            String[] selectionArgs,
            String sortOrder) {
        recordedSelections.add(selection);
        recordedSelectionArgs.add(selectionArgs != null && selectionArgs.length > 0
                ? selectionArgs[0]
                : null);
        if (failQuery) {
            throw new IllegalStateException("query failed");
        }
        long timestamp = selectionArgs == null || selectionArgs.length == 0
                ? Long.MIN_VALUE
                : Long.parseLong(selectionArgs[0]);
        List<Object> result = new ArrayList<>();
        for (Object item : items) {
            if (!(item instanceof fqz)) {
                result.add(item);
                continue;
            }
            fqz clip = (fqz) item;
            long value = clip.e instanceof FakeInstant
                    ? ((FakeInstant) clip.e).toEpochMilli()
                    : ((Number) clip.e).longValue();
            if ("timestamp = ?".equals(selection)) {
                if (value == timestamp) {
                    result.add(item);
                }
            } else if (clip.n() || clip.o() || value >= timestamp) {
                result.add(item);
            }
        }
        result.sort(Comparator.comparingLong((Object value) -> {
            if (!(value instanceof fqz)) {
                return 0L;
            }
            fqz clip = (fqz) value;
            return clip.e instanceof FakeInstant
                    ? ((FakeInstant) clip.e).toEpochMilli()
                    : ((Number) clip.e).longValue();
        }).reversed());
        return result;
    }

    public static void h(Context context, List<Long> ids) {
        if (ids != null) {
            for (Long id : ids) {
                deletedIds.add(id);
                fsl.events.add("delete:" + id);
            }
        }
    }

    static void reset() {
        fsl.primaryTimestamp = 0L;
        fsl.cleanupFailureId = Long.MIN_VALUE;
        fsl.nextCursor = null;
        fsl.failQuery = false;
        fsl.events.clear();
        items.clear();
        deletedIds.clear();
        recordedSelections.clear();
        recordedSelectionArgs.clear();
        lastUriType = -1;
        lastUriId = Long.MIN_VALUE;
        nextUri = null;
        failQuery = false;
    }
}

// Gboard 18.8.4 target stubs (shift +2 relative to 18.8.3; shares superclass jx).
class fre {
    public final frf a;

    fre(frf owner) {
        a = owner;
    }

    public Object call() {
        return null;
    }
}

class frf {
    public final Context b;

    frf(Context context) {
        b = context;
    }
}

class fsn {
    static long primaryTimestamp;
    static long cleanupFailureId = Long.MIN_VALUE;
    static Cursor nextCursor;
    static boolean failQuery;
    static final List<String> events = new ArrayList<>();

    public final Context b;
    public final boolean e;
    public final AtomicInteger f;

    fsn(Context context, boolean disabled, int count) {
        b = context;
        e = disabled;
        f = new AtomicInteger(count);
    }

    public static long a(Context context) {
        return primaryTimestamp;
    }

    private Cursor A(Uri uri, int itemType) {
        events.add("query:" + itemType);
        if (failQuery) {
            throw new IllegalStateException("query failed");
        }
        return nextCursor;
    }

    private void B(Cursor cursor) {
        long id = cursor.getLong(cursor.getColumnIndexOrThrow("_id"));
        if (id == cleanupFailureId) {
            events.add("cleanup-failed:" + id);
            throw new IllegalStateException("cleanup failed for " + id);
        }
        events.add("cleanup:" + id);
    }

    public void h() {}
}

class fse extends jx {
    public final Context e;
    public final List<Object> n;
    public int o;
    public int p;
    public int z;
    public int refreshCount;

    fse(Context context, List<Object> items, int recentCount, int specialCount) {
        e = context;
        n = items;
        o = recentCount;
        z = specialCount;
    }

    public void F() {}

    private void R() {
        refreshCount++;
        int recent = n.indexOf(frb.a);
        int pinned = n.indexOf(frb.b);
        int special = n.indexOf(frb.c);
        if (recent < 0 || pinned < recent || special < pinned) {
            return;
        }
        o = pinned - recent - 1;
        p = special - pinned - 1;
        z = n.size() - special - 1;
    }
}

class frb {
    public static final frb a = new frb(-1L, new FakeInstant(0L), false, false);
    public static final frb b = new frb(-2L, new FakeInstant(0L), false, false);
    public static final frb c = new frb(-3L, new FakeInstant(0L), false, true);

    public final long d;
    public final Object e;
    private final boolean pinned;
    private final boolean special;

    frb(long id, Object timestamp, boolean isPinned, boolean isSpecial) {
        d = id;
        e = timestamp;
        pinned = isPinned;
        special = isSpecial;
    }

    public boolean n() {
        return pinned;
    }

    public boolean o() {
        return special;
    }
}

class fsi {
    static final List<Object> items = new ArrayList<>();
    static final List<Long> deletedIds = new ArrayList<>();
    static final List<String> recordedSelections = new ArrayList<>();
    static final List<String> recordedSelectionArgs = new ArrayList<>();
    static int lastUriType = -1;
    static long lastUriId = Long.MIN_VALUE;
    static Uri nextUri;
    static boolean failQuery;

    public static Uri d(Context context, int type, long id) {
        lastUriType = type;
        lastUriId = id;
        return nextUri;
    }

    public static List<Object> j(
            Context context,
            String selection,
            String[] selectionArgs,
            String sortOrder) {
        recordedSelections.add(selection);
        recordedSelectionArgs.add(selectionArgs != null && selectionArgs.length > 0
                ? selectionArgs[0]
                : null);
        if (failQuery) {
            throw new IllegalStateException("query failed");
        }
        long timestamp = selectionArgs == null || selectionArgs.length == 0
                ? Long.MIN_VALUE
                : Long.parseLong(selectionArgs[0]);
        List<Object> result = new ArrayList<>();
        for (Object item : items) {
            if (!(item instanceof frb)) {
                result.add(item);
                continue;
            }
            frb clip = (frb) item;
            long value = clip.e instanceof FakeInstant
                    ? ((FakeInstant) clip.e).toEpochMilli()
                    : ((Number) clip.e).longValue();
            if ("timestamp = ?".equals(selection)) {
                if (value == timestamp) {
                    result.add(item);
                }
            } else if (clip.n() || clip.o() || value >= timestamp) {
                result.add(item);
            }
        }
        result.sort(Comparator.comparingLong((Object value) -> {
            if (!(value instanceof frb)) {
                return 0L;
            }
            frb clip = (frb) value;
            return clip.e instanceof FakeInstant
                    ? ((FakeInstant) clip.e).toEpochMilli()
                    : ((Number) clip.e).longValue();
        }).reversed());
        return result;
    }

    public static void h(Context context, List<Long> ids) {
        if (ids != null) {
            for (Long id : ids) {
                deletedIds.add(id);
                fsn.events.add("delete:" + id);
            }
        }
    }

    static void reset() {
        fsn.primaryTimestamp = 0L;
        fsn.cleanupFailureId = Long.MIN_VALUE;
        fsn.nextCursor = null;
        fsn.failQuery = false;
        fsn.events.clear();
        items.clear();
        deletedIds.clear();
        recordedSelections.clear();
        recordedSelectionArgs.clear();
        lastUriType = -1;
        lastUriId = Long.MIN_VALUE;
        nextUri = null;
        failQuery = false;
    }
}
