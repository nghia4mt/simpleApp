package app.morphe.patches.gboard.misc.signature

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val CONTEXT_TYPE = "Landroid/content/Context;"
private const val STRING_TYPE = "Ljava/lang/String;"
private const val ARRAYS_EQUALS_SIG = "Ljava/util/Arrays;->equals([B[B)Z"
private const val SHA_256_LITERAL = "SHA-256"

private fun Method.containsString(value: String): Boolean =
    implementation?.instructions?.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference
        ref is StringReference && ref.string == value
    } == true

private fun Method.containsMethodCall(signature: String): Boolean =
    implementation?.instructions?.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference
        ref is MethodReference &&
            "${ref.definingClass}->${ref.name}(${ref.parameterTypes.joinToString("")})${ref.returnType}" == signature
    } == true

private fun ClassDef.hasSha256DigestMethod(): Boolean = methods.any { method ->
    AccessFlags.STATIC.isSet(method.accessFlags) &&
        method.parameterTypes.map { it.toString() } == listOf(CONTEXT_TYPE, STRING_TYPE) &&
        method.returnType == "[B" &&
        method.containsString(SHA_256_LITERAL)
}

private fun Method.isSignatureGateMethod(): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) &&
        parameterTypes.map { it.toString() } == listOf(CONTEXT_TYPE, STRING_TYPE) &&
        returnType == "Z" &&
        containsMethodCall(ARRAYS_EQUALS_SIG)

/**
 * Forces Gboard's internal APK signing certificate check to return true so repackaged/non-root
 * builds do not crash on startup or when opening the keyboard.
 * Structural resolution adapted from kvmy666/gboardplus-patches.
 */
internal val signatureBypassPatch = bytecodePatch(
    description = "Bypasses Gboard's internal APK signing certificate whitelist check.",
) {
    compatibleWith(*AppCompatibilities.gboard())

    execute {
        val matches = mutableListOf<Pair<ClassDef, Method>>()
        classDefForEach { classDef ->
            if (!classDef.hasSha256DigestMethod()) return@classDefForEach
            classDef.methods.filter { it.isSignatureGateMethod() }.forEach { gate ->
                matches += classDef to gate
            }
        }

        if (matches.size != 1) {
            throw PatchException(
                "Expected 1 Gboard signature gate method, found ${matches.size}: " +
                    matches.map { "${it.first.type}->${it.second.name}" },
            )
        }

        val (targetClass, targetMethod) = matches.single()
        val mutableMethod = mutableClassDefBy(targetClass).methods.first { method ->
            method.name == targetMethod.name &&
                method.parameterTypes.map { it.toString() } == targetMethod.parameterTypes.map { it.toString() } &&
                method.returnType == targetMethod.returnType
        }
        mutableMethod.returnEarly(true)
    }
}
