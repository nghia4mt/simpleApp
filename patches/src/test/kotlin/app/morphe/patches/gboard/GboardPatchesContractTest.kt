package app.morphe.patches.gboard

import app.morphe.patches.gboard.clipboard.clipboardHistoryPatch
import app.morphe.patches.gboard.gestures.swipeDownHidePatch
import app.morphe.patches.gboard.privacy.disableTrackersPatch
import app.morphe.patches.gboard.shortcuts.textShortcutsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.BundleVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
        assertEquals("Disable Google & Gboard trackers", disableTrackersPatch.name)
        assertEquals("Text shortcuts (Gõ tắt)", textShortcutsPatch.name)
        assertEquals("Keep recent clipboard (Không tự xoá)", clipboardHistoryPatch.name)
        assertEquals("Swipe down to hide keyboard (Vuốt xuống ẩn bàn phím)", swipeDownHidePatch.name)
    }

    @Test
    fun `bundle verifier includes gboard extension payload`() {
        assertTrue(
            "BundleVerifier must verify extensions/gboard.mpe",
            "extensions/gboard.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
    }
}
