/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/main/extensions/extension/src/main/java/app/andrewliang/extension/AnonymousStories.java
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Modified for simpleApp (Facebook), 2026: gated by
 * Settings.VIEW_STORIES_ANONYMOUSLY (and the shared pause / settings-ready
 * checks) instead of upstream's FacebookSettings, and kept under
 * simpleApp's preferences name.
 */
package app.morphe.extension.facebook.stories;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.facebook.settings.Settings;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.HushfeedPause;

/**
 * Helper for the Facebook "View stories anonymously" patch (un-seen story viewing).
 *
 * <p>Facebook marks a story as seen on the device only when the server answers the seen report.
 * The patch stops that report, so this class keeps the seen state on the device instead:
 *
 * <ol>
 *   <li>{@link #markCardSeen} runs when the viewer shows a story card. When you saw each card of
 *       the stories of one person (a bucket), the bucket is kept with its time stamp.
 *   <li>{@link #isSeen} replaces each read of a seen field. It returns the value from the server,
 *       or {@code true} for a kept card or bucket. A bucket stays seen only while its time stamp
 *       does not change, so a new story shows as new again.
 * </ol>
 *
 * <p>A story is live for 24 hours, so an entry goes after 48 hours. Every entry point fails open:
 * the switch off, a pause, settings not ready, or a failure here, and Facebook goes on as it
 * would have.
 */
public final class AnonymousStories {

    private AnonymousStories() {
    }

    private static final String TAG = "SimpleAppStories";

    private static final String PREFERENCES = "simpleapp_anonymous_stories";

    private static final long KEEP_MS = 48L * 60 * 60 * 1000;

    /** Facebook reads a tree field by the {@code hashCode} of its name. */
    private static final int ID_FIELD = "id".hashCode();

    private static final int BUCKET_FIELD = "is_bucket_seen_by_viewer".hashCode();

    /** The time stamp of a bucket in the story tray. It changes when the person posts a story. */
    private static final int BUCKET_TIME_FIELD = 767170141;

    private static final String CARD = "c:";

    private static final String BUCKET = "b:";

    private static final String TIME = "t:";

    private static final String STORY_CARD = "com.facebook.stories.model.StoryCard";

    /** Kept entries: "c:" + card id, or "b:" + bucket id, to the time that it was saved. */
    private static final Map<String, Long> SAVED = new HashMap<>();

    /** "b:" + bucket id to the tray time stamp of that bucket when it was saved. */
    private static final Map<String, Long> BUCKET_TIMES = new HashMap<>();

    /** The last tray time stamp read for each bucket id, in this process. */
    private static final Map<String, Long> TRAY_TIMES = new HashMap<>();

    private static boolean loaded;

    private static boolean failureLogged;

    private static Method getBooleanValue;

    private static Method getString;

    private static Method getTimeValue;

    static final StoryMarks MARKS = new StoryMarks(SystemClock::elapsedRealtime);

    /** A seen-report call whose held cards can be re-sent if the user taps Mark as seen. */
    static final class Call {
        final WeakReference<Object> sender;
        @Nullable final Object listener;
        final WeakReference<Object> session;
        @Nullable final String first;
        @Nullable final String second;
        @Nullable final String third;
        final boolean peek;

        Call(@Nullable Object sender, @Nullable Object listener, @Nullable Object session,
             @Nullable String first, @Nullable String second, @Nullable String third, boolean peek) {
            this.sender = new WeakReference<>(sender);
            this.listener = listener;
            this.session = new WeakReference<>(session);
            this.first = first;
            this.second = second;
            this.third = third;
            this.peek = peek;
        }
    }

    /** True while the switch holds the seen report back. Never throws. */
    public static boolean blockSeenReport() {
        return enabled();
    }

    /**
     * Filters a seen-report batch: returns {@code ids} unchanged when anonymous viewing is off,
     * {@code null} to hold the batch back, or a new set of only the cards marked via the seen
     * button. Never throws.
     */
    @Nullable
    public static Set<?> toSend(
            @Nullable Object sender,
            @Nullable Object listener,
            @Nullable Object session,
            @Nullable String first,
            @Nullable String second,
            @Nullable String third,
            @Nullable Map<?, ?> filters,
            @Nullable Set<?> ids,
            boolean peek
    ) {
        if (!enabled()) return ids;
        try {
            if (StorySeenButton.switchedOn()) {
                return MARKS.choose(account(session), ids,
                        new Call(sender, listener, session, first, second, third, peek));
            }
        } catch (Throwable t) {
            Log.e(TAG, "toSend failed", t);
        }
        return null;
    }

    /** Sends a previously held card immediately through the sender that held it. Never throws. */
    static boolean sendHeld(@Nullable String account, @Nullable String card) {
        try {
            Call call = MARKS.heldBy(account, card);
            if (call == null) return false;
            Object sender = call.sender.get();
            Object listener = call.listener;
            Object session = call.session.get();
            if (sender == null || listener == null || session == null) return false;
            send(sender, listener, session, call.first, call.second, call.third,
                    null, new LinkedHashSet<String>(), call.peek);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "sendHeld failed", t);
            return false;
        }
    }

    /** Filled in by the patch to invoke Facebook's seen-report sender. */
    public static void send(
            Object sender,
            Object listener,
            Object session,
            @Nullable String first,
            @Nullable String second,
            @Nullable String third,
            @Nullable Map<?, ?> filters,
            Set<?> ids,
            boolean peek
    ) {
    }

    /** Extracts the user ID from an {@code FbUserSession} Parcelable, or null. */
    @Nullable
    public static String account(@Nullable Object session) {
        if (!(session instanceof Parcelable)) return null;
        Parcel parcel = Parcel.obtain();
        try {
            ((Parcelable) session).writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            String id = parcel.readString();
            return id == null || id.isEmpty() ? null : id;
        } catch (Throwable ignored) {
            return null;
        } finally {
            parcel.recycle();
        }
    }

    /** Called when the story viewer shows {@code card} of {@code bucket}. */
    public static void markCardSeen(Object bucket, Object card) {
        if (!enabled()) return;
        try {
            String cardId = id(card);
            String bucketId = id(bucket);
            if (cardId == null || bucketId == null) return;

            long now = System.currentTimeMillis();
            synchronized (SAVED) {
                load();
                SAVED.put(CARD + cardId, now);
                if (allCardsSeen(bucket)) {
                    Long trayTime = TRAY_TIMES.get(bucketId);
                    SAVED.put(BUCKET + bucketId, now);
                    BUCKET_TIMES.put(BUCKET + bucketId, trayTime == null ? 0L : trayTime);
                }
                save(now);
            }
        } catch (Throwable t) {
            Log.e(TAG, "markCardSeen failed", t);
        }
    }

    /**
     * Replaces {@code tree.getBooleanValue(hash)} for a seen field. If a step fails, the value from
     * the server stands, so the patch never shows a seen story as new.
     */
    public static boolean isSeen(Object tree, int hash) {
        boolean server = false;
        try {
            if (getBooleanValue == null) {
                getBooleanValue = find(tree.getClass(), "getBooleanValue", int.class);
                getString = find(tree.getClass(), "getString", int.class);
                getTimeValue = find(tree.getClass(), "getTimeValue", int.class);
            }
            server = (Boolean) getBooleanValue.invoke(tree, hash);
            if (!enabled()) return server;
            Object id = getString.invoke(tree, ID_FIELD);
            if (id == null) return server;

            synchronized (SAVED) {
                load();
                if (hash != BUCKET_FIELD) return server || SAVED.containsKey(CARD + id);

                long time = (Long) getTimeValue.invoke(tree, BUCKET_TIME_FIELD);
                TRAY_TIMES.put(id.toString(), time);
                if (server) return true;

                Long savedTime = BUCKET_TIMES.get(BUCKET + id);
                if (savedTime == null) return false;
                if (savedTime == 0L) {
                    // Saved before the tray read this bucket: this read shows the stories you saw.
                    BUCKET_TIMES.put(BUCKET + id, time);
                    save(System.currentTimeMillis());
                    return true;
                }
                return time <= savedTime;
            }
        } catch (Throwable t) {
            if (!failureLogged) {
                failureLogged = true;
                Log.e(TAG, "isSeen failed", t);
            }
            return server;
        }
    }

    /**
     * True when each card of the bucket is saved. The bucket model lists its cards in the one
     * no-argument getter that returns a list of story cards. Its name changes with each release,
     * so it is found by what it returns.
     */
    private static boolean allCardsSeen(Object bucket) throws Exception {
        for (Class<?> c = bucket.getClass(); c != null; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (method.getParameterTypes().length != 0) continue;
                if (!List.class.isAssignableFrom(method.getReturnType())) continue;
                method.setAccessible(true);
                Object value = method.invoke(bucket);
                if (!(value instanceof List) || ((List<?>) value).isEmpty()) continue;
                if (!isStoryCard(((List<?>) value).get(0))) continue;

                for (Object card : (List<?>) value) {
                    String cardId = id(card);
                    if (cardId == null) return false;
                    if (!SAVED.containsKey(CARD + cardId) && !isCardSeen(card)) return false;
                }
                return true;
            }
        }
        return false;
    }

    /**
     * The seen state of a story card, from the card itself. It is true for a card that the server
     * already marked as seen, so the viewer did not show it again. The patch replaces this body
     * with a call to the seen getter of the story card, whose name changes with each release.
     */
    public static boolean isCardSeen(Object card) {
        return false;
    }

    /** True when the switch is on, settings are ready, and nothing is paused. Never throws. */
    private static boolean enabled() {
        try {
            return Utils.settingsReady() && !HushfeedPause.isPaused()
                    && Settings.VIEW_STORIES_ANONYMOUSLY.get();
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isStoryCard(Object value) {
        if (value == null) return false;
        for (Class<?> c = value.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals(STORY_CARD)) return true;
        }
        return false;
    }

    /** The result of the kept {@code getId()} of a story bucket or card. */
    private static String id(Object model) throws Exception {
        Object id = find(model.getClass(), "getId").invoke(model);
        return id == null ? null : id.toString();
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        SharedPreferences preferences = preferences();
        if (preferences == null) return;
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            String key = entry.getKey();
            if (!(entry.getValue() instanceof Long)) continue;
            if (key.startsWith(TIME)) {
                BUCKET_TIMES.put(key.substring(TIME.length()), (Long) entry.getValue());
            } else {
                SAVED.put(key, (Long) entry.getValue());
            }
        }
    }

    private static void save(long now) {
        Iterator<Map.Entry<String, Long>> iterator = SAVED.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Long> entry = iterator.next();
            if (now - entry.getValue() > KEEP_MS) {
                BUCKET_TIMES.remove(entry.getKey());
                iterator.remove();
            }
        }
        SharedPreferences preferences = preferences();
        if (preferences == null) return;
        SharedPreferences.Editor editor = preferences.edit().clear();
        for (Map.Entry<String, Long> entry : SAVED.entrySet()) {
            editor.putLong(entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, Long> entry : BUCKET_TIMES.entrySet()) {
            editor.putLong(TIME + entry.getKey(), entry.getValue());
        }
        editor.apply();
    }

    private static SharedPreferences preferences() {
        try {
            Application application = (Application) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication")
                    .invoke(null);
            return application == null
                    ? null
                    : application.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method find(Class<?> type, String name, Class<?>... parameters)
            throws NoSuchMethodException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Method method = c.getDeclaredMethod(name, parameters);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) {
            }
        }
        throw new NoSuchMethodException(name);
    }
}
