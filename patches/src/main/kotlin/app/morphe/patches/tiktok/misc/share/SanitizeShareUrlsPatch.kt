/*
 * Forked from:
 * https://gitlab.com/ReVanced/revanced-patches/-/blob/main/patches/src/main/kotlin/app/revanced/patches/tiktok/misc/share/SanitizeShareUrlsPatch.kt
 */
package app.morphe.patches.tiktok.misc.share

import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstruction
import app.morphe.util.addInstructions
import app.morphe.util.addInstructionsWithLabels
import app.morphe.patches.tiktok.misc.settings.configurableBytecodePatch as bytecodePatch
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.SettingsStatusLoadFingerprint
import app.morphe.patches.tiktok.misc.settings.settingsPatch
import app.morphe.patches.tiktok.shared.requireLocals
import app.morphe.patches.tiktok.shared.requireRegisters
import app.morphe.util.numberOfParameterRegisters
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method

private const val EXTENSION_CLASS_DESCRIPTOR = "Lapp/morphe/extension/tiktok/share/ShareUrlSanitizer;"
private const val WHAT = "Sanitize sharing links"

/** A long or a double takes two registers of the frame; everything else takes one. */
private fun widthOf(type: String) = if (type == "J" || type == "D") 2 else 1

/**
 * The register parameter [index] arrives in, worked out from the registers the frame actually
 * holds: `this` takes one and a long or a double two, so counting places in the list is right
 * only when nothing before it is wide.
 */
internal fun Method.parameterRegister(index: Int): Int =
    implementation!!.registerCount - numberOfParameterRegisters +
        (if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1) +
        parameterTypes.take(index).sumOf { widthOf(it.toString()) }

/**
 * A share link builder and the register its link comes in.
 */
internal class ShareLinkSite(val method: MutableMethod, val urlRegister: Int)

/** TikTok's builder, which takes the link second. Nothing is written. */
internal fun tikTokShareLinkSite(method: MutableMethod): ShareLinkSite {
    // The parameter has to be the string the extension is declared to take. The
    // fingerprint asks for two strings somewhere in the list, not for this one here.
    check(method.parameterTypes.getOrNull(1)?.toString() == "Ljava/lang/String;") {
        "$WHAT: ${method.definingClass}->${method.name} does not take the URL as its " +
            "second parameter: ${method.parameterTypes.joinToString()}"
    }
    // The rewrite returns at once, so v0 may be a parameter; the frame has to hold it.
    method.requireRegisters(WHAT, 1)
    return ShareLinkSite(method, method.parameterRegister(1))
}

/**
 * The link goes through the extension at the top of the builder. TikTok's builder returns what
 * comes back.
 */
internal fun ShareLinkSite.hook() {
    // Range form: a parameter of a large frame sits past v15.
    val url = "{v$urlRegister .. v$urlRegister}"
    method.addInstructions(
        0,
        """
            invoke-static/range $url, $EXTENSION_CLASS_DESCRIPTOR->rewriteShareUrl(Ljava/lang/String;)Ljava/lang/String;
            move-result-object v0
            return-object v0
        """,
    )
}

@Suppress("unused")
val sanitizeShareUrlsPatch = bytecodePatch(
    name = "Sanitize sharing links",
    description = "Removes the tracking codes from TikTok links you share, so the link " +
        "carries less about you. It can also swap tiktok.com for another site. On by default. " +
        "Turn it off in simpleApp settings > Privacy.",
    default = true,
) {
    category("Interaction")
    dependsOn(settingsPatch, sharedExtensionPatch)

    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        // Everything is found and checked before anything is written.
        val site = tikTokShareLinkSite(ShareUrlTrackerFingerprint.method)

        SettingsStatusLoadFingerprint.method.addInstruction(
            0,
            "invoke-static {}, " +
                "Lapp/morphe/extension/tiktok/settings/SettingsStatus;->enableSanitizeShareUrls()V",
        )
        site.hook()
    }
}
