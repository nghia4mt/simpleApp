package app.morphe.patches.instagram.shared

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.util.ControlFlow
import app.morphe.util.RegisterLiveness
import app.morphe.util.readOnly
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.Reference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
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

internal fun Instruction.methodRef(): MethodReference? = ref() as? MethodReference

internal fun Instruction.fieldRef(): FieldReference? = ref() as? FieldReference

internal fun Instruction.loadsLiteral(value: Int): Boolean =
    opcode in setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16) &&
        (this as NarrowLiteralInstruction).narrowLiteral == value

internal fun Instruction.writesRegister(register: Int): Boolean {
    if (!opcode.setsRegister()) return false
    val dest = (this as? OneRegisterInstruction)?.registerA ?: return false
    return dest == register || (opcode.setsWideRegister() && dest + 1 == register)
}

internal fun ClassDef.originalClassName(): String? {
    val redexField = staticFields
        .firstOrNull { it.name == "__redex_internal_original_name" }
        ?.let { (it.initialValue as? StringEncodedValue)?.value }
    if (!redexField.isNullOrBlank()) {
        return redexField.substringAfterLast('.').substringBefore('$')
    }
    val annotation = annotations.firstOrNull {
        it.type == "Lcom/facebook/redex/annotations/ObfuscatedName;" ||
            it.type == "Ldalvik/annotation/SourceDebugExtension;"
    } ?: return null
    val raw = (annotation.elements.firstOrNull()?.value as? StringEncodedValue)?.value ?: return null
    return raw.substringAfterLast('.').substringBefore('$')
}

internal fun Method.parameterRegister(parameterIndex: Int): String {
    require(parameterIndex in parameterTypes.indices) { "$definingClass->$name has no parameter $parameterIndex" }
    val self = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    val offset = self + parameterTypes.take(parameterIndex).sumOf {
        val t = it.toString()
        if (t == "J" || t == "D") 2 else 1
    }
    return "p$offset"
}

internal fun Method.parameterRegisterNumber(parameterIndex: Int): Int =
    localRegisterCount() + parameterRegister(parameterIndex).removePrefix("p").toInt()

internal fun Method.branchTarget(index: Int): Int {
    val code = readOnlyInstructions()
    val insn = code.getOrNull(index) as? OffsetInstruction ?: return -1
    val addresses = code.runningFold(0) { acc, i -> acc + i.codeUnits }
    val targetAddr = addresses[index] + insn.codeOffset
    return code.indices.firstOrNull { addresses[it] == targetAddr } ?: -1
}

internal fun Method.freeLocalsAt(
    patch: String,
    index: Int,
    count: Int,
    highest: Int = 15,
    except: Collection<Int> = emptyList(),
): List<Int> {
    val liveness = RegisterLiveness.of(this)
    val live = liveness.liveInto(index).toMutableSet()
    if (index > 0) {
        ControlFlow.of(this).exceptional[index - 1].forEach { live += liveness.liveInto(it) }
    }
    val free = (0 until minOf(localRegisterCount(), highest + 1))
        .filter { it !in live && it !in except }
    if (free.size < count) {
        throw PatchException(
            "$patch: $definingClass->$name has ${free.size} free local(s) <= v$highest at $index, needs $count",
        )
    }
    return free.take(count)
}
