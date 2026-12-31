package app.morphe.patches.youtube

import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.youtube.interaction.downloads.downloadsPatch
import app.morphe.patches.youtube.layout.hide.endscreencards.hideEndScreenCardsPatch
import app.morphe.patches.youtube.layout.hide.shorts.hideShortsComponentsPatch
import app.morphe.patches.youtube.layout.sponsorblock.sponsorBlockPatch
import app.morphe.patches.youtube.misc.fix.padding.fixPagePaddingPatch
import app.morphe.patches.youtube.misc.litho.filter.lithoFilterPatch
import app.morphe.patches.youtube.misc.litho.filter.renderNextFilterPatch
import app.morphe.patches.youtube.misc.navigation.browseIdHookPatch
import app.morphe.patches.youtube.misc.proto.elementProtoParserHookPatch
import app.morphe.patches.shared.misc.gms.GMS_CORE_VENDOR_GROUP_ID
import app.morphe.patches.youtube.misc.gms.gmsCoreSupportPatch
import app.morphe.patches.youtube.misc.settings.settingsPatch
import app.morphe.util.BundleVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubePatchesContractTest {

    @Test
    fun `youtube patches declare official google package name and signers`() {
        val compat = AppCompatibilities.youtube().single()
        assertEquals("com.google.android.youtube", compat.packageName)
        assertTrue(!compat.signatures.isNullOrEmpty())
        assertTrue(compat.targets.isNotEmpty())
        assertTrue(compat.targets.any { it.version == "21.50.524" })
        assertTrue(compat.targets.any { it.version == "21.51.370" })
    }

    @Test
    fun `youtube minimal patches are instantiable with expected metadata`() {
        assertEquals("SponsorBlock", sponsorBlockPatch.name)
        assertEquals("Hide Shorts components", hideShortsComponentsPatch.name)
        assertEquals("Downloads", downloadsPatch.name)
        assertEquals("Hide end screen cards", hideEndScreenCardsPatch.name)
        assertEquals("GmsCore support", gmsCoreSupportPatch.name)
    }

    @Test
    fun `gmscore support uses morphe microg 8 package prefix and declares dialog strings`() {
        assertEquals("app.morphe", GMS_CORE_VENDOR_GROUP_ID)

        val sharedStrings = java.io.File("src/main/resources/addresources/values/shared/strings.xml")
            .takeIf { it.exists() }
            ?: java.io.File("patches/src/main/resources/addresources/values/shared/strings.xml")
        val content = sharedStrings.readText()
        assertTrue(content.contains("name=\"gms_core_dialog_old_microg_title\""))
        assertTrue(content.contains("name=\"gms_core_dialog_old_microg_message\""))
    }

    @Test
    fun `downloads settings chain includes fixPagePaddingPatch`() {
        assertTrue(
            "settingsPatch must include fixPagePaddingPatch",
            fixPagePaddingPatch in settingsPatch.dependencies
        )
        assertTrue(
            "downloadsPatch must depend on downloadsResourcePatch which depends on settingsPatch",
            downloadsPatch.dependencies.any { settingsPatch in it.dependencies }
        )
    }

    @Test
    fun `hide shorts chain wires RenderNext filtering and browse id hook`() {
        assertTrue(
            "hideShortsComponentsPatch must depend on lithoFilterPatch",
            lithoFilterPatch in hideShortsComponentsPatch.dependencies
        )
        assertTrue(
            "hideShortsComponentsPatch must depend on browseIdHookPatch for playlist protection",
            browseIdHookPatch in hideShortsComponentsPatch.dependencies
        )
        assertTrue(
            "lithoFilterPatch must depend on renderNextFilterPatch so RenderNext Shorts cannot bypass Litho filters",
            renderNextFilterPatch in lithoFilterPatch.dependencies
        )
        assertTrue(
            "renderNextFilterPatch must depend on elementProtoParserHookPatch for CSS-styled element hiding",
            elementProtoParserHookPatch in renderNextFilterPatch.dependencies
        )
    }

    @Test
    fun `bundle verifier includes youtube extension payloads`() {
        assertTrue(
            "BundleVerifier must verify extensions/shared-youtube.mpe",
            "extensions/shared-youtube.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
        assertTrue(
            "BundleVerifier must verify extensions/youtube.mpe",
            "extensions/youtube.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
    }
}
