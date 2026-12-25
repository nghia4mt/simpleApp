package app.morphe.patches.gboard

import app.morphe.patches.gboard.shortcuts.textShortcutsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.BundleVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GboardPatchesContractTest {

    @Test
    fun `gboard patches declare official compatibility target and signers`() {
        val compat = AppCompatibilities.gboard().single()
        assertEquals("com.google.android.inputmethod.latin", compat.packageName)
        assertTrue(!compat.signatures.isNullOrEmpty())
        assertTrue(compat.targets.any { it.version == AppCompatibilities.GBOARD_1883_VERSION_NAME })
    }

    @Test
    fun `gboard patches are instantiable with expected metadata`() {
        assertEquals("Text shortcuts", textShortcutsPatch.name)
        assertTrue(
            "Text shortcuts description must mention text shortcuts",
            textShortcutsPatch.description.orEmpty().contains("text shortcuts", ignoreCase = true),
        )
    }

    @Test
    fun `gboard exposes only the Text shortcuts public patch`() {
        val removedPatchClasses = listOf(
            "app.morphe.patches.gboard.clipboard.ClipboardHistoryPatchKt",
            "app.morphe.patches.gboard.gestures.SwipeDownHidePatchKt",
            "app.morphe.patches.gboard.privacy.DisableTrackersPatchKt",
        )
        removedPatchClasses.forEach { className ->
            val present = runCatching { Class.forName(className) }.isSuccess
            assertFalse("Removed Gboard patch must not be bundled: $className", present)
        }

        assertEquals(
            "Gboard bundle must contain only the Text shortcuts patch plus its two internal dependencies",
            setOf(
                "SharedExtensionPatchKt",
                "SignatureBypassPatchKt",
                "TextShortcutsPatchKt",
            ),
            compiledGboardPatchClasses(),
        )
    }

    @Test
    fun `bundle verifier includes gboard extension payload`() {
        assertTrue(
            "BundleVerifier must verify extensions/gboard.mpe",
            "extensions/gboard.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
    }

    private fun compiledGboardPatchClasses(): Set<String> {
        val packageUrls = GboardPatchesContractTest::class.java.classLoader
            .getResources("app/morphe/patches/gboard")
            .toList()
        require(packageUrls.isNotEmpty()) { "Gboard patch package is missing from the test classpath" }
        return packageUrls.flatMap { url ->
            require(url.protocol == "file") { "Expected a directory classpath entry, got $url" }
            File(url.toURI()).walkTopDown()
                .filter { it.isFile && it.name.endsWith("PatchKt.class") }
                .map { it.name.removeSuffix(".class") }
                .toList()
        }.toSet()
    }
}
