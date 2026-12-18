/*
 * Forked from:
 * https://github.com/SysAdminDoc/Hushfacebook/blob/main/extensions/facebook/src/main/java/app/morphe/extension/facebook/stories/StoryMarks.java
 * Copyright 2026 Hushfacebook contributors (GPL-3.0).
 */
package app.morphe.extension.facebook.stories;

import androidx.annotation.Nullable;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * The story cards you tapped Mark as seen on while viewing anonymously, and what became of each.
 *
 * <p>A card is known by the id Facebook's seen helper queues for it, the same string the report of
 * viewed stories lists in {@code story_ids_list}. Everything here belongs to the account it happened
 * on, by the session's user ID: a mark made on one account is never sent for another, and with no
 * account nothing is marked, kept or sent.
 */
final class StoryMarks {
    /** How long a mark waits for a send, and how long a held card or a sent one is remembered. */
    static final long LIFETIME_MS = 24L * 60 * 60 * 1000;

    static final int MAX_MARKS = 200;
    static final int MAX_SENT = 500;
    static final int MAX_HELD = 300;

    /** Where a card stands. */
    enum State {
        /** Held back like any other while you view anonymously. */
        UNMARKED,
        /** Marked, and waiting for the next send to carry it. */
        MARKED,
        /** Marked and handed to Facebook's send. */
        SENT,
    }

    /** A card a batch held back: the account, the card, the send that held it, and when. */
    private static final class Held {
        final String account;
        final String card;
        final AnonymousStories.Call call;
        final long at;

        Held(String account, String card, AnonymousStories.Call call, long at) {
            this.account = account;
            this.card = card;
            this.call = call;
            this.at = at;
        }
    }

    private final LongSupplier clock;
    private final LinkedHashMap<String, Long> marked = new LinkedHashMap<>();
    private final LinkedHashMap<String, Long> sent = new LinkedHashMap<>();
    private final LinkedHashMap<String, Held> held = new LinkedHashMap<>();

    StoryMarks(LongSupplier clock) {
        this.clock = clock;
    }

    /** Where {@code card} stands for {@code account}, UNMARKED for either null. */
    synchronized State state(@Nullable String account, @Nullable String card) {
        if (account == null || card == null) return State.UNMARKED;
        prune(clock.getAsLong());
        String id = id(account, card);
        if (sent.containsKey(id)) return State.SENT;
        return marked.containsKey(id) ? State.MARKED : State.UNMARKED;
    }

    /**
     * Marks {@code card} for {@code account}. A mark stays until a send carries it, and a card
     * already sent stays sent.
     */
    synchronized State mark(@Nullable String account, @Nullable String card) {
        if (account == null || card == null) return State.UNMARKED;
        long now = clock.getAsLong();
        prune(now);
        String id = id(account, card);
        if (sent.containsKey(id)) return State.SENT;
        if (marked.containsKey(id)) return State.MARKED;
        marked.put(id, now);
        trim(marked, MAX_MARKS);
        return State.MARKED;
    }

    /** The send a batch of {@code account}'s held {@code card} back from, or null when none is kept. */
    @Nullable
    synchronized AnonymousStories.Call heldBy(@Nullable String account, @Nullable String card) {
        if (account == null || card == null) return null;
        prune(clock.getAsLong());
        Held entry = held.get(id(account, card));
        return entry == null ? null : entry.call;
    }

    /**
     * Picks what goes out of {@code ids}, a batch of {@code account}'s card ids on its way out
     * through {@code call}: a new set holding only the marked cards of {@code ids} and the marked
     * cards {@code account} held back before from a send of the same kind, or null when there are
     * none. Keeps the other cards of {@code ids} as held back.
     */
    @Nullable
    synchronized Set<String> choose(
            @Nullable String account,
            @Nullable Set<?> ids,
            AnonymousStories.Call call
    ) {
        if (account == null) return null;
        long now = clock.getAsLong();
        prune(now);
        Set<String> chosen = new LinkedHashSet<>();
        if (ids != null) {
            for (Object entry : ids.toArray()) {
                if (!(entry instanceof String) || ((String) entry).isEmpty()) continue;
                String card = (String) entry;
                String id = id(account, card);
                if (marked.containsKey(id)) {
                    chosen.add(card);
                } else if (!sent.containsKey(id)) {
                    held.remove(id);
                    held.put(id, new Held(account, card, call, now));
                }
            }
            trim(held, MAX_HELD);
        }
        for (Held entry : held.values()) {
            if (entry.account.equals(account) && entry.call.peek == call.peek
                    && marked.containsKey(id(account, entry.card))) {
                chosen.add(entry.card);
            }
        }
        if (chosen.isEmpty()) return null;
        for (String card : chosen) {
            String id = id(account, card);
            held.remove(id);
            marked.remove(id);
            sent.remove(id);
            sent.put(id, now);
        }
        trim(sent, MAX_SENT);
        return chosen;
    }

    /** Forgets everything. */
    synchronized void clear() {
        marked.clear();
        sent.clear();
        held.clear();
    }

    private static String id(String account, String card) {
        return account + "/" + card;
    }

    private void prune(long now) {
        marked.values().removeIf(at -> expired(at, now));
        sent.values().removeIf(at -> expired(at, now));
        held.values().removeIf(entry -> expired(entry.at, now));
    }

    private static boolean expired(long at, long now) {
        return now - at >= LIFETIME_MS;
    }

    private static <K, V> void trim(Map<K, V> map, int max) {
        Iterator<K> oldest = map.keySet().iterator();
        while (map.size() > max && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
    }
}
