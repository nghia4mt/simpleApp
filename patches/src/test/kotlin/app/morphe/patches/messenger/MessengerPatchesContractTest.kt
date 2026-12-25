package app.morphe.patches.messenger

import app.morphe.patches.messenger.ads.hideChatAdsPatch
import app.morphe.patches.messenger.privacy.allowScreenshotsPatch
import app.morphe.patches.messenger.privacy.appearOfflinePatch
import app.morphe.patches.messenger.privacy.hideMetaAiButtonPatch
import app.morphe.patches.messenger.privacy.hidePeopleYouMayKnowPatch
import app.morphe.patches.messenger.privacy.hideReadReceiptsPatch
import app.morphe.patches.messenger.privacy.hideTypingIndicatorPatch
import app.morphe.patches.messenger.privacy.viewStoriesAnonymouslyPatch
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
        assertEquals("591.1.0.72.94", AppCompatibilities.MESSENGER_TARGET_VERSION)
        assertTrue(348119572 in AppCompatibilities.MESSENGER_TARGET_VERSION_CODES)
        assertTrue(compat.targets.any { it.version == AppCompatibilities.MESSENGER_TARGET_VERSION })
        assertTrue(compat in AppCompatibilities.declared())
    }

    @Test
    fun `messenger patches expose minimal requested features`() {
        assertEquals("Hide ads in chats", hideChatAdsPatch.name)
        assertEquals("Hide read receipts", hideReadReceiptsPatch.name)
        assertEquals("Hide typing indicator", hideTypingIndicatorPatch.name)
        assertEquals("Allow screenshots", allowScreenshotsPatch.name)
        assertEquals("Appear offline", appearOfflinePatch.name)
        assertEquals("Hide People You May Know", hidePeopleYouMayKnowPatch.name)
        assertEquals("Hide Meta AI button", hideMetaAiButtonPatch.name)
        assertEquals("View stories anonymously", viewStoriesAnonymouslyPatch.name)
    }

    @Test
    fun `bundle verifier includes messenger extension payload`() {
        assertTrue(
            "BundleVerifier must verify extensions/messenger.mpe",
            "extensions/messenger.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
    }
}
