package app.morphe.patches.facebook.layout.theme

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.facebook.misc.extension.EXTENSION_PACKAGE
import app.morphe.util.classDefForEachReferencing
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.SwitchPayload

private const val REACT_TEXT_MANAGER = "Lcom/facebook/react/views/text/ReactTextViewManager;"
private const val SPANNABLE = "Landroid/text/Spannable;"

internal fun branchTargets(instructions: List<Instruction>): Set<Int> {
    val addresses = instructions.runningFold(0) { address, it -> address + it.codeUnits }
    val indexOfAddress = addresses.withIndex().associate { (index, address) -> address to index }
    val targets = mutableSetOf<Int>()
    instructions.forEachIndexed { index, instruction ->
        if (instruction !is OffsetInstruction) return@forEachIndexed
        val target = addresses[index] + instruction.codeOffset
        if (instruction.opcode == Opcode.PACKED_SWITCH || instruction.opcode == Opcode.SPARSE_SWITCH) {
            val payload = instructions[indexOfAddress.getValue(target)] as SwitchPayload
            payload.switchElements.forEach { element -> indexOfAddress[addresses[index] + element.offset]?.let(targets::add) }
        } else {
            indexOfAddress[target]?.let(targets::add)
        }
    }
    return targets
}

internal fun BytecodePatchContext.reactTextBuilders(): Pair<String, List<Method>> {
    val manager = classDefByOrNull(REACT_TEXT_MANAGER) ?: throw PatchException("This build has no $REACT_TEXT_MANAGER")
    val callback = manager.interfaces.singleOrNull { type ->
        classDefByOrNull(type)?.methods?.toList()?.let { methods ->
            methods.size == 1 && methods.single().let {
                it.parameterTypes.map(CharSequence::toString) == listOf(SPANNABLE) && it.returnType == "V"
            }
        } == true
    } ?: throw PatchException("$REACT_TEXT_MANAGER implements no single (Spannable)V callback")

    val builders = mutableListOf<Method>()
    classDefForEachReferencing(types = listOf(callback)) { classDef: ClassDef ->
        if (classDef.type.startsWith(EXTENSION_PACKAGE)) return@classDefForEachReferencing
        classDef.methods.filterTo(builders) { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == SPANNABLE &&
                method.parameterTypes.any { it.toString() == callback }
        }
    }
    return callback to builders
}
