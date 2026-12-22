package app.morphe.patches.messenger

import app.morphe.patches.messenger.ads.hideChatAdsPatch
import app.morphe.patches.messenger.privacy.hideReadReceiptsPatch
import app.morphe.patches.messenger.privacy.hideTypingIndicatorPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.BundleVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessengerPatchesContractTest {

    @Test
    fun `messenger patches declare default manufacturer package name and signers`() {
        val compat = AppCompatibilities.messenger().single()
        assertEquals("com.facebook.orca", compat.packageName)
        assertTrue(!compat.signatures.isNullOrEmpty())
        assertTrue(compat.targets.any { it.version == AppCompatibilities.MESSENGER_TARGET_VERSION })
        assertTrue(compat in AppCompatibilities.declared())
    }

    @Test
    fun `messenger patches expose minimal requested features enabled by default`() {
        assertEquals("Hide ads in chats", hideChatAdsPatch.name)
        assertTrue(hideChatAdsPatch.use)
        assertEquals("Hide read receipts", hideReadReceiptsPatch.name)
        assertTrue(hideReadReceiptsPatch.use)
        assertEquals("Hide typing indicator", hideTypingIndicatorPatch.name)
        assertTrue(hideTypingIndicatorPatch.use)
    }

    @Test
    fun `bundle verifier includes messenger extension payload`() {
        assertTrue(
            "BundleVerifier must verify extensions/messenger.mpe",
            "extensions/messenger.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
    }
}
