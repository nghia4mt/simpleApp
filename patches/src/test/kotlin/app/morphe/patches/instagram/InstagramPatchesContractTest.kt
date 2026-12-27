package app.morphe.patches.instagram

import app.morphe.patches.instagram.direct.screenshots.allowScreenshotsPatch
import app.morphe.patches.instagram.feed.home.hideHomeFeedPatch
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.BundleVerifier
import org.junit.Assert.assertEquals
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
    fun `instagram phase 1 patches expose expected metadata and default enabled`() {
        assertEquals("Allow screenshots", allowScreenshotsPatch.name)
        assertTrue("Allow screenshots should default to enabled", allowScreenshotsPatch.default)
        assertTrue(instagramExtensionPatch in allowScreenshotsPatch.dependencies)

        assertEquals("Hide the home feed", hideHomeFeedPatch.name)
        assertTrue("Hide the home feed should default to enabled", hideHomeFeedPatch.default)
        assertTrue(instagramExtensionPatch in hideHomeFeedPatch.dependencies)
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
