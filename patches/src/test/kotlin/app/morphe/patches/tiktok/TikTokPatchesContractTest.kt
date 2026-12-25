package app.morphe.patches.tiktok

import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.feedfilter.removeFeedAdsPatch
import app.morphe.util.BundleVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokPatchesContractTest {

    @Test
    fun `tiktok patches declare official compatibility target and signer`() {
        val compat = AppCompatibilities.tiktok().single()
        assertEquals(AppCompatibilities.TIKTOK_PACKAGE, compat.packageName)
        assertTrue(!compat.signatures.isNullOrEmpty())
        assertTrue(AppCompatibilities.TIKTOK_4833_VERSION_CODE in AppCompatibilities.TIKTOK_VERSION_CODES)
        assertTrue(compat.targets.any { it.version == "48.3.3" })
        assertTrue(compat.targets.any { it.version == "48.2.1" })
        assertTrue(compat in AppCompatibilities.declared())
    }

    @Test
    fun `remove feed ads patch is enabled by default and covers sponsored ads`() {
        assertEquals("Remove feed ads", removeFeedAdsPatch.name)
        assertTrue("Remove feed ads should default to enabled", removeFeedAdsPatch.default)
        val desc = removeFeedAdsPatch.description.orEmpty()
        assertTrue(desc.contains("Được tài trợ", ignoreCase = true))
        assertTrue(desc.contains("Feed filter", ignoreCase = true))
    }

    @Test
    fun `bundle verifier includes tiktok extension payload`() {
        assertTrue(
            "BundleVerifier must verify extensions/tiktok.mpe",
            "extensions/tiktok.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
    }
}
