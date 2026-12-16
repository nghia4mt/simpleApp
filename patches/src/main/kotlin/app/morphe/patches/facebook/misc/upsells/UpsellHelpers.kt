package app.morphe.patches.facebook.misc.upsells

import app.morphe.patches.facebook.feed.holdsString
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val IMMUTABLE_LIST = "Lcom/google/common/collect/ImmutableList;"
internal const val IMMUTABLE_COPY = "$IMMUTABLE_LIST->copyOf(Ljava/util/Collection;)$IMMUTABLE_LIST"

internal fun definesImmutableCopy(immutableList: ClassDef): Boolean = immutableList.methods.any {
    it.name == "copyOf" && AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == IMMUTABLE_LIST &&
        it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/util/Collection;")
}

internal fun isEnumNaming(classDef: ClassDef, names: List<String>): Boolean =
    classDef.superclass == "Ljava/lang/Enum;" &&
        classDef.methods.any { it.name == "<clinit>" && names.all { name -> holdsString(it, name) } }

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
