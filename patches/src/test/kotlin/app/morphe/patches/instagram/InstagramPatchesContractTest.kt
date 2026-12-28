package app.morphe.patches.instagram

import app.morphe.patches.instagram.direct.screenshots.allowScreenshotsPatch
import app.morphe.patches.instagram.download.reel.downloadReelPatch
import app.morphe.patches.instagram.download.story.downloadStoryPatch
import app.morphe.patches.instagram.download.video.downloadVideoPatch
import app.morphe.patches.instagram.download.voice.downloadVoiceMessagesPatch
import app.morphe.patches.instagram.feed.home.hideHomeFeedPatch
import app.morphe.patches.instagram.feed.suggestions.hideSuggestedAccountsPatch
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.reels.cleanup.cleanUpReelsPatch
import app.morphe.patches.instagram.reels.tab.hideReelsTabPatch
import app.morphe.patches.instagram.stories.strangers.hideStrangerStoriesPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.BundleVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramPatchesContractTest {

    @Test
    fun `instagram patches declare official compatibility target and signers`() {
        val compat = AppCompatibilities.instagram().single()
        assertEquals("com.instagram.android", compat.packageName)
        assertTrue(!compat.signatures.isNullOrEmpty())
        assertEquals("460.0.0.45.74", AppCompatibilities.INSTAGRAM_TARGET_VERSION)
        assertEquals(386614099, AppCompatibilities.INSTAGRAM_TARGET_VERSION_CODE)
        assertTrue(compat.targets.any { it.version == AppCompatibilities.INSTAGRAM_TARGET_VERSION })
        assertTrue(compat in AppCompatibilities.declared())
    }

    @Test
    fun `instagram phase 1 and phase 2 patches expose expected metadata and default enabled`() {
        assertEquals("Allow screenshots", allowScreenshotsPatch.name)
        assertTrue("Allow screenshots should default to enabled", allowScreenshotsPatch.default)
        assertTrue(instagramExtensionPatch in allowScreenshotsPatch.dependencies)

        assertEquals("Hide the home feed", hideHomeFeedPatch.name)
        assertTrue("Hide the home feed should default to enabled", hideHomeFeedPatch.default)
        assertTrue(instagramExtensionPatch in hideHomeFeedPatch.dependencies)

        assertEquals("Download any reel", downloadReelPatch.name)
        assertTrue("Download any reel should default to enabled", downloadReelPatch.default)
        assertTrue(instagramExtensionPatch in downloadReelPatch.dependencies)

        assertEquals("Download any story", downloadStoryPatch.name)
        assertTrue("Download any story should default to enabled", downloadStoryPatch.default)
        assertTrue(instagramExtensionPatch in downloadStoryPatch.dependencies)

        assertEquals("Download any video", downloadVideoPatch.name)
        assertTrue("Download any video should default to enabled", downloadVideoPatch.default)
        assertTrue(instagramExtensionPatch in downloadVideoPatch.dependencies)

        assertEquals("Download voice messages", downloadVoiceMessagesPatch.name)
        assertTrue("Download voice messages should default to enabled", downloadVoiceMessagesPatch.default)
        assertTrue(instagramExtensionPatch in downloadVoiceMessagesPatch.dependencies)

        assertEquals("Clean up Reels", cleanUpReelsPatch.name)
        assertTrue("Clean up Reels should default to enabled", cleanUpReelsPatch.default)
        assertTrue(instagramExtensionPatch in cleanUpReelsPatch.dependencies)

        assertEquals("Hide the Reels tab", hideReelsTabPatch.name)
        assertTrue("Hide the Reels tab should default to enabled", hideReelsTabPatch.default)
        assertTrue(instagramExtensionPatch in hideReelsTabPatch.dependencies)
    }

    @Test
    fun `instagram opt-in suggestions and stranger stories patches default to disabled`() {
        assertEquals("Hide suggested accounts", hideSuggestedAccountsPatch.name)
        assertFalse("Hide suggested accounts should default to disabled", hideSuggestedAccountsPatch.default)
        assertTrue(instagramExtensionPatch in hideSuggestedAccountsPatch.dependencies)
        assertFalse("Must not depend on Hide the home feed", hideHomeFeedPatch in hideSuggestedAccountsPatch.dependencies)

        assertEquals("Hide stranger stories", hideStrangerStoriesPatch.name)
        assertFalse("Hide stranger stories should default to disabled", hideStrangerStoriesPatch.default)
        assertTrue(instagramExtensionPatch in hideStrangerStoriesPatch.dependencies)
    }

    @Test
    fun `bundle verifier includes instagram extension payload`() {
        assertTrue(
            "BundleVerifier must verify extensions/instagram.mpe",
            "extensions/instagram.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
    }

    @Test
    fun `bundle description mentions instagram target version`() {
        BundleVerifier.requireTargetDescription(
            "Instagram ${AppCompatibilities.INSTAGRAM_TARGET_VERSION} " +
                AppCompatibilities.declared()
                    .flatMap { it.targets }
                    .mapNotNull { it.version }
                    .distinct()
                    .joinToString(" "),
        )
    }
}
