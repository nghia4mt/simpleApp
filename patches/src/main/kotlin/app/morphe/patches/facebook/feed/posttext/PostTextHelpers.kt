package app.morphe.patches.facebook.feed.posttext

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.facebook.feed.aidetected.EXTENSION_CLASSES
import app.morphe.util.classDefForEachReferencing
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private fun loadsString(method: Method, string: String): Boolean = method.implementation?.instructions?.any {
    (it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO) &&
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == string
} == true

internal fun BytecodePatchContext.methodsWithString(string: String): List<Method> {
    val methods = mutableListOf<Method>()
    classDefForEachReferencing(strings = listOf(string)) { classDef ->
        if (classDef.type.startsWith(EXTENSION_CLASSES)) return@classDefForEachReferencing
        classDef.methods.filterTo(methods) { loadsString(it, string) }
    }
    return methods
}
