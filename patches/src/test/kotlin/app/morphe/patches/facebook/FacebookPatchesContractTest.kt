package app.morphe.patches.facebook

import app.morphe.patches.facebook.ads.removeAdsPatch
import app.morphe.patches.facebook.downloads.photo.downloadPhotoPatch
import app.morphe.patches.facebook.downloads.story.downloadStoryPatch
import app.morphe.patches.facebook.downloads.video.downloadVideoPatch
import app.morphe.patches.facebook.feed.reels.hideFeedReelsPatch
import app.morphe.patches.facebook.feed.suggested.hideSuggestedPostsPatch
import app.morphe.patches.facebook.privacy.blockTrackersPatch
import app.morphe.patches.facebook.stories.anonymous.viewStoriesAnonymouslyPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.BundleVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FacebookPatchesContractTest {

    @Test
    fun `facebook patches declare official compatibility target and signers`() {
        val compat = AppCompatibilities.facebook().single()
        assertEquals("com.facebook.katana", compat.packageName)
        assertTrue(!compat.signatures.isNullOrEmpty())
        assertEquals("591.1.0.61.56", AppCompatibilities.FACEBOOK_TARGET_VERSION)
        assertEquals(708120120, AppCompatibilities.FACEBOOK_TARGET_VERSION_CODE)
        assertTrue(compat.targets.any { it.version == AppCompatibilities.FACEBOOK_TARGET_VERSION })
        assertTrue(compat.targets.any { it.version == AppCompatibilities.FACEBOOK_PREVIOUS_VERSION })
    }

    @Test
    fun `facebook minimal patches expose expected 8 features`() {
        assertEquals("Remove ads", removeAdsPatch.name)
        assertEquals("Download any video", downloadVideoPatch.name)
        assertEquals("Download any story", downloadStoryPatch.name)
        assertEquals("Download any photo", downloadPhotoPatch.name)
        assertEquals("Block trackers", blockTrackersPatch.name)
        assertEquals("View stories anonymously", viewStoriesAnonymouslyPatch.name)
        assertEquals("Hide Reels in the feed", hideFeedReelsPatch.name)
        assertEquals("Hide Suggested for you", hideSuggestedPostsPatch.name)
    }

    @Test
    fun `bundle verifier includes facebook extension payload`() {
        assertTrue(
            "BundleVerifier must verify extensions/facebook.mpe",
            "extensions/facebook.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
    }

    @Test
    fun `settings patch includes resigned self-trust dependencies`() {
        val deps = app.morphe.patches.facebook.misc.settings.settingsPatch.dependencies
        assertTrue(
            "settingsPatch must include ownSignersPatch",
            app.morphe.patches.facebook.misc.resignedtrust.ownSignersPatch in deps,
        )
        assertTrue(
            "settingsPatch must include fbnsSignersPatch",
            app.morphe.patches.facebook.misc.resignedtrust.fbnsSignersPatch in deps,
        )
    }
}
