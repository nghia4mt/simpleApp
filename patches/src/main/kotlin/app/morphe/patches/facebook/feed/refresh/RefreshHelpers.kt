package app.morphe.patches.facebook.feed.refresh

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal fun enumConstant(enum: ClassDef, name: String): String? {
    val clinit = enum.methods.firstOrNull { it.name == "<clinit>" } ?: return null
    var last: String? = null
    for (instruction in clinit.implementation?.instructions?.toList().orEmpty()) {
        when (val reference = (instruction as? ReferenceInstruction)?.reference) {
            is StringReference -> last = reference.string
            is FieldReference -> if (instruction.opcode == Opcode.SPUT_OBJECT && reference.type == enum.type &&
                reference.definingClass == enum.type && last == name
            ) {
                return reference.toString()
            }
            else -> {}
        }
    }
    return null
}
