package app.morphe.patches.facebook.ads

import app.morphe.patcher.patch.patch
import app.morphe.patches.facebook.ads.sponsoredmarketplace.hideSponsoredMarketplaceListingsPatch
import app.morphe.patches.facebook.ads.sponsoredposts.hideSponsoredPostsPatch
import app.morphe.patches.facebook.ads.sponsoredprofile.hideSponsoredProfilePostsPatch
import app.morphe.patches.facebook.ads.sponsoredreels.hideSponsoredReelsPatch
import app.morphe.patches.facebook.ads.sponsoredsearch.hideSponsoredSearchResultsPatch
import app.morphe.patches.facebook.ads.sponsoredstories.hideSponsoredStoriesPatch
import app.morphe.patches.shared.compat.AppCompatibilities

@Suppress("unused")
val removeAdsPatch = patch(
    name = "Remove ads",
    description = "Removes sponsored and promoted posts from the news feed, story ads, Reels & Watch ads, " +
        "search ads, profile/Page ads, and Marketplace sponsored listings.",
    default = true,
) {
    category("Ads")
    compatibleWith(*AppCompatibilities.facebook())
    dependsOn(
        hideSponsoredPostsPatch,
        hideSponsoredStoriesPatch,
        hideSponsoredReelsPatch,
        hideSponsoredSearchResultsPatch,
        hideSponsoredProfilePostsPatch,
        hideSponsoredMarketplaceListingsPatch,
    )
}
