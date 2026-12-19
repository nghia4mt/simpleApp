package app.morphe.patches.tiktok.feedfilter

import app.morphe.patcher.Fingerprint

/**
 * The getter every consumer reads a main-feed response through. It keeps its real name on
 * supported builds (upstream Hushfeed hooks the same getter for its Feed filter on TikTok
 * 48.2.1), so name plus shape is the contract; the body is not inspected.
 */
internal object FeedItemListGetItemsFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;",
    name = "getItems",
    returnType = "Ljava/util/List;",
    parameters = emptyList(),
)
