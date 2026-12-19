package app.morphe.patches.tiktok.feedfilter

import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.SettingsStatusLoadFingerprint
import app.morphe.patches.tiktok.misc.settings.configurableBytecodePatch as bytecodePatch
import app.morphe.patches.tiktok.misc.settings.settingsPatch
import app.morphe.util.addInstruction

private const val FEED_ITEMS_FILTER_DESCRIPTOR =
    "Lapp/morphe/extension/tiktok/feedfilter/FeedItemsFilter;"

@Suppress("unused")
val removeFeedAdsPatch = bytecodePatch(
    name = "Remove feed ads",
    description = "Takes sponsored videos (\"Được tài trợ\") out of the home feed, along with " +
        "creator commission posts, paid partnerships and branded content. Defaults to on in " +
        "simpleApp settings > Feed filter. Profile, search and opened videos are not touched.",
    default = true,
) {
    category("Feed filter")
    dependsOn(settingsPatch, sharedExtensionPatch)

    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        SettingsStatusLoadFingerprint.method.addInstruction(
            0,
            "invoke-static {}, " +
                "Lapp/morphe/extension/tiktok/settings/SettingsStatus;->enableRemoveFeedAds()V",
        )

        // Last shared boundary before TikTok consumes a home-feed response. The extension
        // fails open, so a filter failure can never break the feed getter.
        FeedItemListGetItemsFingerprint.method.addInstruction(
            0,
            "invoke-static/range { p0 .. p0 }, " +
                "$FEED_ITEMS_FILTER_DESCRIPTOR->filterAdsOnRead(" +
                "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;)V",
        )
    }
}
