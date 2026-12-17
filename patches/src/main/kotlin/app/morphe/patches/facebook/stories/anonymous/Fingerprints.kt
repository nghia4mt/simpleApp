/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/main/patches/src/main/kotlin/app/andrewliang/patches/facebook/anonymousstoryviews/AnonymousStoryViewsPatch.kt
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Modified for simpleApp (Facebook), 2026: declared against 590.1.0.55.111 /
 * 589.0.0.103.55 instead of upstream's 577.0.0.50.72. The anchors below are the
 * upstream ones (kept class names and literal strings, which survive Redex), so
 * they are expected to hold on 589/590, but that is not verified against a real
 * 589/590 build here.
 */
package app.morphe.patches.facebook.stories.anonymous

import app.morphe.patcher.Fingerprint

/** Kept name. The stories of one person, as the tray holds them. */
internal const val STORY_BUCKET = "Lcom/facebook/stories/model/StoryBucket;"

/** Kept name. One story, in the viewer and in the tray. */
internal const val STORY_CARD = "Lcom/facebook/stories/model/StoryCard;"

/** Kept name. The concrete story card whose seen getter the patch looks for. */
internal const val REGULAR_STORY_CARD = "Lcom/facebook/audience/snacks/model/RegularStoryCard;"

/**
 * The hashes of the seen fields: `"is_seen_by_viewer"` of a story and `"is_bucket_seen_by_viewer"`
 * of the stories of one person. Facebook reads a tree field by the `hashCode` of its name.
 */
internal val SEEN_FIELDS = setOf(
    "is_seen_by_viewer".hashCode(),
    "is_bucket_seen_by_viewer".hashCode(),
)

/**
 * `getRequest` of the class that tells the server which stories you saw. Redex keeps the method
 * name. The field names of the request are string literals.
 */
internal object StorySeenRequestFingerprint : Fingerprint(
    name = "getRequest",
    strings = listOf("story_ids_list", "is_story_peek_view"),
)

/**
 * The seen helper of the story viewer. It runs for each card that the viewer shows, and it flushes
 * its queue with the reason "max_queue_size" when the queue is full.
 */
internal object SeenHelperFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("max_queue_size"),
    custom = { method, _ ->
        method.parameterTypes.map { it.toString() }.containsAll(listOf(STORY_BUCKET, STORY_CARD))
    },
)
