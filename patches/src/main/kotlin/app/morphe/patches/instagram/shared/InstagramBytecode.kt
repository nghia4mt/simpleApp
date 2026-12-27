package app.morphe.patches.instagram.shared

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.util.readOnly
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.Reference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.util.logging.Logger

internal const val EXTENSION_ROOT = "Lapp/morphe/extension/"
internal const val INSTAGRAM_EXTENSION_PACKAGE = "Lapp/morphe/extension/instagram"
internal const val INSTAGRAM_HOOKS_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/InstagramHooks;"
internal const val INSTAGRAM_SETTINGS_STATUS_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/settings/SettingsStatus;"

internal val instagramLog: Logger = Logger.getLogger("simpleApp-instagram")

internal fun BytecodePatchContext.requireInstagramStatus(name: String): MutableMethod {
    val cls = mutableClassDefByOrNull(INSTAGRAM_SETTINGS_STATUS_CLASS)
        ?: throw PatchException("Instagram extension class $INSTAGRAM_SETTINGS_STATUS_CLASS is missing")
    return cls.methods.singleOrNull {
        it.name == name && it.parameterTypes.isEmpty() && it.returnType == "Z"
    } ?: throw PatchException("SettingsStatus.$name()Z not found in $INSTAGRAM_SETTINGS_STATUS_CLASS")
}

internal fun BytecodePatchContext.enableInstagramStatus(name: String) {
    requireInstagramStatus(name).returnEarly(true)
}

internal fun Method.readOnlyInstructions(): List<Instruction> =
    readOnly().implementation?.instructions?.toList().orEmpty()

internal fun Instruction.ref(): Reference? = (this as? ReferenceInstruction)?.reference

internal fun Method.stringAt(index: Int): String? =
    (readOnlyInstructions().getOrNull(index)?.ref() as? StringReference)?.string

internal fun Method.loadsString(value: String): Boolean =
    readOnlyInstructions().any { (it.ref() as? StringReference)?.string == value }

internal fun Method.loadsStringContaining(fragment: String): Boolean =
    readOnlyInstructions().any { (it.ref() as? StringReference)?.string?.contains(fragment) == true }

internal fun Method.localRegisterCount(): Int {
    val total = implementation?.registerCount
        ?: throw PatchException("$definingClass->$name has no implementation")
    val paramWords = parameterTypes.sumOf {
        val type = it.toString()
        if (type == "J" || type == "D") 2 else 1
    } + if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    return total - paramWords
}

internal fun Method.jumpTargets(): Set<Int> {
    val instructions = readOnlyInstructions()
    if (instructions.isEmpty()) return emptySet()
    val addresses = instructions.runningFold(0) { acc, insn -> acc + insn.codeUnits }
    val indexAt = instructions.indices.associateBy { addresses[it] }
    return buildSet {
        instructions.forEachIndexed { index, insn ->
            if (insn is OffsetInstruction && insn.opcode != Opcode.FILL_ARRAY_DATA) {
                val target = indexAt[addresses[index] + insn.codeOffset]
                if (target != null) {
                    if (insn.opcode == Opcode.PACKED_SWITCH || insn.opcode == Opcode.SPARSE_SWITCH) {
                        val payload = instructions[target] as? SwitchPayload
                        payload?.switchElements?.forEach { elem ->
                            indexAt[addresses[index] + elem.offset]?.let(::add)
                        }
                    } else {
                        add(target)
                    }
                }
            }
        }
    }
}

internal fun Instruction.invokeRegisters(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

internal fun Instruction.virtualReceiver(): Int? = when (opcode) {
    Opcode.INVOKE_VIRTUAL -> (this as FiveRegisterInstruction).registerC
    Opcode.INVOKE_VIRTUAL_RANGE -> (this as RegisterRangeInstruction).startRegister
    else -> null
}

internal fun Method.mutableCopy(context: BytecodePatchContext): MutableMethod {
    val cls = context.mutableClassDefByOrNull(definingClass)
        ?: throw PatchException("Missing mutable class $definingClass")
    val params = parameterTypes.map(CharSequence::toString)
    return cls.methods.single {
        it.name == name &&
            it.returnType == returnType &&
            it.parameterTypes.map(CharSequence::toString) == params
    }
}
