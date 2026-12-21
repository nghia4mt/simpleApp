/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/5db2e57e133aede5297c48b419168cf30fd89953/patches/src/main/kotlin/app/andrewliang/patches/facebook/resignedtrust/RestoreTrustPatch.kt
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Modified for simpleApp (Facebook), 2026: ported ownSignersPatch and fbnsSignersPatch
 * from Hushfacebook as nameless dependencies of settingsPatch.
 */
package app.morphe.patches.facebook.misc.resignedtrust

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.facebook.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.facebook.misc.extension.facebookExtensionPatch
import app.morphe.patches.facebook.misc.extension.patchLog
import app.morphe.patches.facebook.misc.extension.requireLocals
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PACKAGE_INFO = "Landroid/content/pm/PackageInfo;"
private const val SIGNING_INFO = "Landroid/content/pm/SigningInfo;"

private const val FACEBOOK_SIGNATURE = "$EXTENSION_PACKAGE/misc/FacebookSignature;"
private const val ORIGINAL_SIGNERS =
    "$FACEBOOK_SIGNATURE->originalSigners($PACKAGE_INFO)Ljava/util/List;"
private const val FBNS_SIGNERS =
    "$FACEBOOK_SIGNATURE->fbnsSigners($PACKAGE_INFO[Landroid/content/pm/Signature;)[Landroid/content/pm/Signature;"

private const val OWN_SIGNERS_FIX = "Own signers fix"
private const val FBNS_FIX = "Push service signer fix"

private fun Method.callsMethod(definingClass: String, name: String): Boolean =
    implementation?.instructions?.any { instruction ->
        val ref = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        ref != null && ref.definingClass == definingClass && ref.name == name
    } == true

private fun Method.readsField(definingClass: String, name: String): Boolean =
    implementation?.instructions?.any { instruction ->
        val ref = (instruction as? ReferenceInstruction)?.reference as? FieldReference
        ref != null && ref.definingClass == definingClass && ref.name == name
    } == true

/**
 * The method that gives Facebook's security code the signers of a package.
 * Reads `SigningInfo.getApkContentsSigners`, `SigningInfo.getSigningCertificateHistory`,
 * and `PackageInfo.signatures` with zero parameters.
 */
internal object PackageSignersFingerprint : Fingerprint(
    parameters = listOf(),
    custom = { method, _ ->
        method.callsMethod(SIGNING_INFO, "getApkContentsSigners") &&
            method.callsMethod(SIGNING_INFO, "getSigningCertificateHistory") &&
            method.readsField(PACKAGE_INFO, "signatures")
    },
)

/**
 * Facebook's push service package check, which hashes a package's signer with SHA-256 and
 * compares it against Meta's certificates.
 */
internal object FbnsPackageCheckFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("PackageInfoUtil", "Failed to create SHA-256 hash"),
    custom = { method, _ ->
        method.readsField(PACKAGE_INFO, "signatures")
    },
)

/**
 * Restores Facebook's original certificate to Facebook's own package signer reader on every
 * re-signed build so internal trust checks don't silently drop screens (profiles from groups/search,
 * Marketplace listings, etc.).
 */
internal val ownSignersPatch = patch {
    dependsOn(facebookExtensionPatch)

    executeBytecode {
        try {
            answerOwnSigners()
        } catch (missing: Exception) {
            val why = if (missing is PatchException) {
                missing.message
            } else {
                "${missing::class.java.name}: ${missing.message}"
            }
            patchLog.warning(
                "$OWN_SIGNERS_FIX: $why. Profiles, posts and Marketplace listings may not open on a re-signed build.",
            )
        }
    }
}

/**
 * Restores Facebook's original certificate to FBNS's push service package check on every
 * re-signed build so `:notification` doesn't restart in a loop.
 */
internal val fbnsSignersPatch = patch {
    dependsOn(facebookExtensionPatch)

    executeBytecode {
        val method = try {
            FbnsPackageCheckFingerprint.method
        } catch (missing: Exception) {
            patchLog.warning(
                "$FBNS_FIX: Facebook's push service package check wasn't found. " +
                    "A re-signed build may keep restarting its push service.",
            )
            return@executeBytecode
        }
        try {
            method.routeFbnsSigners()
        } catch (refused: PatchException) {
            patchLog.warning(
                "${refused.message} A re-signed build may keep restarting its push service.",
            )
        }
    }
}

internal fun BytecodePatchContext.answerOwnSigners() {
    val method = PackageSignersFingerprint.method
    val owner = mutableClassDefBy(method.definingClass)

    val packageInfoFields = owner.fields.filter { it.type.toString() == PACKAGE_INFO }
    if (packageInfoFields.size != 1) {
        throw PatchException(
            "expected 1 PackageInfo field on ${method.definingClass}, found ${packageInfoFields.size}",
        )
    }
    val packageInfo = packageInfoFields.single().name

    val signers = method.returnType.toString()
    val constructor = mutableClassDefBy(signers).methods.singleOrNull {
        it.name == "<init>" &&
            it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/util/List;", "Z", "Z")
    }
    if (constructor == null) {
        throw PatchException("$signers has no (List, boolean, boolean) constructor")
    }

    method.answerOriginalSigners(packageInfo, signers)
}

internal fun MutableMethod.answerOriginalSigners(packageInfo: String, signers: String) {
    requireLocals(OWN_SIGNERS_FIX, 3)
    addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p0
            iget-object v0, v0, $definingClass->$packageInfo:$PACKAGE_INFO
            invoke-static { v0 }, $ORIGINAL_SIGNERS
            move-result-object v1
            if-eqz v1, :original
            new-instance v0, $signers
            const/4 v2, 0x0
            invoke-direct { v0, v1, v2, v2 }, $signers-><init>(Ljava/util/List;ZZ)V
            return-object v0
        """,
        ExternalLabel("original", getInstruction(0)),
    )
}

internal fun MutableMethod.routeFbnsSigners() {
    val (index, info, signatures) = fbnsSignersRead()
    addInstructions(
        index + 1,
        """
            invoke-static { v$info, v$signatures }, $FBNS_SIGNERS
            move-result-object v$signatures
        """,
    )
}

internal fun MutableMethod.fbnsSignersRead(): Triple<Int, Int, Int> {
    val reads = implementation!!.instructions.withIndex().filter { (_, instruction) ->
        instruction.opcode == Opcode.IGET_OBJECT &&
            ((instruction as ReferenceInstruction).reference as FieldReference).let {
                it.definingClass == PACKAGE_INFO && it.name == "signatures"
            }
    }
    val (index, read) = reads.singleOrNull()
        ?: throw PatchException(
            "$FBNS_FIX: expected one read of PackageInfo.signatures in the push service's package check, " +
                "found ${reads.size}.",
        )
    val signatures = (read as TwoRegisterInstruction).registerA
    val info = read.registerB
    if (signatures == info || signatures > 15 || info > 15) {
        throw PatchException(
            "$FBNS_FIX: the package check reads signatures into v$signatures from v$info, which the call can't name.",
        )
    }
    return Triple(index, info, signatures)
}
