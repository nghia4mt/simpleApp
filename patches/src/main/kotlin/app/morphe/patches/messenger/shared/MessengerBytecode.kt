/*
 * Shared bytecode helpers for Messenger patches, adapted from
 * SysAdminDoc/HushMessenger (GPL-3.0).
 */
package app.morphe.patches.messenger.shared

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.TryBlock
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import java.util.logging.Logger

internal const val EXTENSION_PACKAGE = "Lapp/morphe/extension/messenger"
internal const val HOOKS_CLASS = "$EXTENSION_PACKAGE/MessengerHooks;"
internal const val SETTINGS_CLASS = "$EXTENSION_PACKAGE/settings/Settings;"
internal const val SETTINGS_STATUS_CLASS = "$EXTENSION_PACKAGE/settings/SettingsStatus;"
internal const val FB_USER_SESSION = "Lcom/facebook/auth/usersession/FbUserSession;"
internal const val THREAD_KEY_TYPE = "Lcom/facebook/messaging/model/threadkey/ThreadKey;"
internal const val IMMUTABLE_LIST = "Lcom/google/common/collect/ImmutableList;"
internal const val CONTEXT = "Landroid/content/Context;"
internal const val STRING = "Ljava/lang/String;"

internal val messengerLog: Logger = Logger.getLogger("simpleApp-messenger")

internal fun ClassDef.isMessengerExtension(): Boolean = type.startsWith("$EXTENSION_PACKAGE/")

internal fun Method.isMessengerExtension(): Boolean = definingClass.startsWith("$EXTENSION_PACKAGE/")

internal fun BytecodePatchContext.messengerClasses(): List<ClassDef> =
    mutableListOf<ClassDef>().apply {
        classDefForEach { if (!it.isMessengerExtension()) add(it) }
    }

internal fun BytecodePatchContext.enableMessengerStatus(name: String) {
    val cls = mutableClassDefByOrNull(SETTINGS_STATUS_CLASS)
        ?: throw PatchException("Messenger extension class $SETTINGS_STATUS_CLASS is missing")
    val method = cls.methods.singleOrNull {
        it.name == name && it.parameterTypes.isEmpty() && it.returnType == "Z"
    } ?: throw PatchException("SettingsStatus.$name()Z not found in $SETTINGS_STATUS_CLASS")
    method.returnEarly(true)
}

internal fun Method.hookId(): String =
    "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

internal fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

internal fun Instruction.ref() = (this as? ReferenceInstruction)?.reference

internal fun Method.stringLiterals(): Set<String> =
    code().mapNotNull { (it.ref() as? StringReference)?.string }.toSet()

internal fun Method.originalClassName(): String? {
    val annotation = annotations.firstOrNull {
        it.type == "Ldalvik/annotation/SourceDebugExtension;" ||
            it.type == "Lcom/facebook/redex/annotations/ObfuscatedName;"
    } ?: return null
    val value = annotation.elements.firstOrNull()?.value as? StringEncodedValue ?: return null
    return value.value
}

internal fun Method.parameterRegister(slot: Int): Int {
    val total = implementation?.registerCount ?: throw PatchException("Method ${hookId()} has no implementation")
    val paramWords = parameterTypes.sumOf { if (it == "J" || it == "D") 2 else 1 } +
        if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    var reg = total - paramWords
    if (slot == 0) return reg
    if (!AccessFlags.STATIC.isSet(accessFlags)) reg += 1
    val startIndex = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    for (i in 0 until (slot - startIndex)) {
        val type = parameterTypes[i].toString()
        reg += if (type == "J" || type == "D") 2 else 1
    }
    return reg
}

internal fun Instruction.args(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

internal fun List<Instruction>.branchTarget(index: Int): Int {
    val insn = getOrNull(index) as? OffsetInstruction ?: return -1
    val addresses = runningFold(0) { acc, i -> acc + i.codeUnits }
    val targetAddr = addresses[index] + insn.codeOffset
    return indices.firstOrNull { addresses[it] == targetAddr } ?: -1
}

internal fun Method.jumpTargets(): Set<Int> {
    val instructions = code()
    if (instructions.isEmpty()) return emptySet()
    val addresses = instructions.runningFold(0) { acc, i -> acc + i.codeUnits }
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

internal fun Method.localRegisterCount(): Int {
    val total = implementation?.registerCount ?: return -1
    val paramWords = parameterTypes.sumOf {
        val type = it.toString()
        if (type == "J" || type == "D") 2 else 1
    } + if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    return total - paramWords
}

internal fun Method.canInjectSwitch(): Boolean =
    localRegisterCount() >= 1 && (returnType == "V" || returnType == "Z" || returnType.startsWith("L"))

internal fun MutableMethod.validateScratch() {
    if (implementation == null) {
        throw PatchException("Method ${hookId()} has no implementation")
    }
    if (localRegisterCount() < 1) {
        throw PatchException("Method ${hookId()} has no local scratch register")
    }
}

internal fun MutableMethod.injectSwitch(getter: String, booleanReturn: String = "0x0") {
    validateScratch()
    if (returnType != "V" && returnType != "Z" && !returnType.startsWith("L")) {
        throw PatchException("Unexpected hook return type $returnType on ${hookId()}")
    }
    val returnCode = when (returnType) {
        "V" -> "return-void"
        "Z" -> "const/4 v0, $booleanReturn\nreturn v0"
        else -> "const/4 v0, 0x0\nreturn-object v0"
    }
    addInstructionsWithLabels(
        0,
        """
        invoke-static {}, $getter
        move-result v0
        if-eqz v0, :stock_behavior
        $returnCode
        """.trimIndent(),
        ExternalLabel("stock_behavior", getInstruction(0)),
    )
}

/**
 * Redex string tables: static (I)String methods switching on an int key straight to a string constant.
 */
internal fun redexStringTables(classes: Iterable<ClassDef>): Map<String, Map<Int, String>> = buildMap {
    for (method in classes.asSequence().flatMap { it.methods }) {
        if (!AccessFlags.STATIC.isSet(method.accessFlags)
            || method.returnType != STRING
            || method.parameterTypes.map { it.toString() } != listOf("I")
        ) continue
        val instructions = method.code()
        val switch = instructions.firstOrNull()?.takeIf {
            it.opcode == Opcode.PACKED_SWITCH || it.opcode == Opcode.SPARSE_SWITCH
        } as? OffsetInstruction ?: continue
        val addresses = instructions.runningFold(0) { acc, i -> acc + i.codeUnits }
        val indexAt = instructions.indices.associateBy { addresses[it] }
        val payload = indexAt[switch.codeOffset]?.let(instructions::get) as? SwitchPayload ?: continue
        val cases = payload.switchElements.mapNotNull { case ->
            val at = indexAt[case.offset] ?: return@mapNotNull null
            val load = instructions[at]
            val exit = instructions.getOrNull(at + 1)
            val str = (load.ref() as? StringReference)?.string
            if (str == null
                || load.opcode !in setOf(Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO)
                || exit?.opcode != Opcode.RETURN_OBJECT
                || (exit as OneRegisterInstruction).registerA != (load as OneRegisterInstruction).registerA
            ) null else case.key to str
        }.toMap()
        if (cases.isNotEmpty()) put(method.hookId(), cases)
    }
}

internal fun List<Instruction>.tableLookupAt(at: Int, tables: Map<String, Map<Int, String>>): String? {
    val call = getOrNull(at) as? FiveRegisterInstruction ?: return null
    val table = tables[call.ref()?.toString()] ?: return null
    val key = getOrNull(at - 1) ?: return null
    return if (call.opcode == Opcode.INVOKE_STATIC
        && call.registerCount == 1
        && key.opcode in setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST)
        && (key as? OneRegisterInstruction)?.registerA == call.registerC
    ) table[(key as? NarrowLiteralInstruction)?.narrowLiteral] else null
}

internal fun Method.allStrings(tables: Map<String, Map<Int, String>>): Set<String> {
    val instructions = code()
    return buildSet {
        instructions.forEachIndexed { idx, insn ->
            (insn.ref() as? StringReference)?.string?.let(::add)
            instructions.tableLookupAt(idx, tables)?.let(::add)
        }
    }
}

/**
 * Checks whether a method is a Messenger plugin gate (cached boolean reading a kill switch or plugin anchor).
 */
internal fun Method.isPluginGate(anchors: Set<String>, tables: Map<String, Map<Int, String>>): Boolean {
    if (AccessFlags.STATIC.isSet(accessFlags) || returnType != "Z" || parameterTypes.isNotEmpty()) return false
    val instructions = code()
    if (instructions.size < 6) return false
    val cacheHead = pluginGateHead() ?: return false
    if (instructions[cacheHead].ref() !is FieldReference) return false
    val strings = allStrings(tables)
    return anchors.any { it in strings }
}

internal fun Method.pluginGateHead(): Int? {
    val instructions = code()
    val first = instructions.getOrNull(0) ?: return null
    if (first.opcode == Opcode.IGET_OBJECT) return 0
    if (first.opcode == Opcode.MOVE_OBJECT_FROM16 && instructions.getOrNull(1)?.opcode == Opcode.IGET_OBJECT) return 1
    return null
}

private val RETURNS = setOf(Opcode.RETURN_VOID, Opcode.RETURN, Opcode.RETURN_WIDE, Opcode.RETURN_OBJECT)

private fun Instruction.writesEither(first: Int?, second: Int?): Boolean {
    val destination = (this as? OneRegisterInstruction)?.registerA ?: return false
    return opcode.setsRegister() && (destination == first || destination == second ||
        (opcode.setsWideRegister() && (destination + 1 == first || destination + 1 == second)))
}

private fun rethrowOnlyWrites(code: List<Instruction>, tryBlocks: List<TryBlock<*>>): Set<Int> {
    val addresses = code.runningFold(0) { address, instruction -> address + instruction.codeUnits }
    return code.indices.filter { start ->
        val caught = (code[start] as? OneRegisterInstruction)?.registerA
        val end = (start + 1 until code.size).firstOrNull { code[it].opcode == Opcode.THROW }
        code[start].opcode == Opcode.MOVE_EXCEPTION && caught != null && end != null &&
            (code[end] as OneRegisterInstruction).registerA == caught &&
            tryBlocks.none { block ->
                block.startCodeAddress < addresses[end + 1] && addresses[start] < block.startCodeAddress + block.codeUnitCount
            } &&
            (start + 1 until end).all { i ->
                val instruction = code[i]
                val target = (instruction as? OffsetInstruction)?.let { addresses[i] + it.codeOffset }
                instruction.opcode !in RETURNS && !instruction.writesEither(caught, null) &&
                    (target == null || target in addresses[start + 1]..addresses[end])
            }
    }.toSet()
}

private fun Method.validatedPluginGate(): Pair<FieldReference, FieldReference>? {
    val impl = implementation ?: return null
    val locals = localRegisterCount()
    if (locals < 1) return null
    val code = impl.instructions.toList()
    if (code.size < 6) return null
    val self = impl.registerCount - 1
    val head = pluginGateHead() ?: return null
    if (self >= 16 && locals < 2) return null

    val copy = code.firstOrNull() as? TwoRegisterInstruction
    val rethrown = rethrowOnlyWrites(code, impl.tryBlocks)
    val handlers = rethrown.flatMap { start ->
        start..(start + 1 until code.size).first { code[it].opcode == Opcode.THROW }
    }.toSet()
    val first = code.getOrNull(head) as? TwoRegisterInstruction ?: return null
    val enabled = code.getOrNull(head + 1) ?: return null
    val disabled = code.getOrNull(head + 2) ?: return null
    val enabledRegister = (enabled as? OneRegisterInstruction)?.registerA ?: return null
    val disabledRegister = (disabled as? OneRegisterInstruction)?.registerA ?: return null
    val tail = code.takeLast(5)
    val tailCache = tail.getOrNull(0) as? TwoRegisterInstruction ?: return null
    val compare = tail.getOrNull(2) as? TwoRegisterInstruction ?: return null
    val headCacheRef = code[head].ref() as? FieldReference ?: return null
    val tailCacheRef = tail[0].ref() as? FieldReference ?: return null
    val sentinelRef = tail[1].ref() as? FieldReference ?: return null

    val headOk = if (head == 1) {
        copy?.registerA == 0 && copy.registerB == self && first.registerB == 0 && first.registerA == 1 &&
            (1 until code.size - 5).none { it !in handlers && code[it].writesEither(0, null) }
    } else {
        first.registerA == 0 && first.registerB == self
    }
    if (!headOk
        || code[head].opcode != Opcode.IGET_OBJECT
        || enabled.opcode != Opcode.CONST_4
        || (enabled as? WideLiteralInstruction)?.wideLiteral != 1L
        || disabled.opcode != Opcode.CONST_4
        || (disabled as? WideLiteralInstruction)?.wideLiteral != 0L
        || enabledRegister !in 2 until self
        || disabledRegister !in 2 until self
        || enabledRegister == disabledRegister
        || code.withIndex().drop(head + 3).any { (index, instruction) ->
            index !in rethrown && instruction.writesEither(enabledRegister, disabledRegister)
        }
        || tail.map { it.opcode } != listOf(Opcode.IGET_OBJECT, Opcode.SGET_OBJECT, Opcode.IF_EQ, Opcode.RETURN, Opcode.RETURN)
        || tailCache.registerA != 1
        || tailCache.registerB != first.registerB
        || tailCacheRef != headCacheRef
        || sentinelRef.type != headCacheRef.type
        || (tail[1] as? OneRegisterInstruction)?.registerA != 0
        || compare.registerA != 1
        || compare.registerB != 0
        || (tail[2] as? OffsetInstruction)?.codeOffset != 3
        || (tail[3] as? OneRegisterInstruction)?.registerA != enabledRegister
        || (tail[4] as? OneRegisterInstruction)?.registerA != disabledRegister
    ) {
        return null
    }
    return headCacheRef to sentinelRef
}

/**
 * Injects a runtime switch at the top of a Messenger plugin gate, writing the gate's own
 * disabled sentinel into its cache field when enabled so repeated calls in the same composite stay consistent.
 */
internal fun MutableMethod.injectPluginGate(getter: String): Boolean {
    val validated = validatedPluginGate()
    if (validated == null) {
        messengerLog.warning("Skipped plugin gate hook on ${hookId()}: failed strict plugin gate validation")
        return false
    }
    val (cache, disabled) = validated
    val self = (implementation?.registerCount ?: 1) - 1
    val (read, write) = if (self < 16) {
        "iget-object v0, v$self, $cache" to "iput-object v0, v$self, $cache"
    } else {
        "move-object/from16 v0, v$self\niget-object v0, v0, $cache" to
            "move-object/from16 v1, v$self\niput-object v0, v1, $cache"
    }
    addInstructionsWithLabels(
        0,
        """
        $read
        if-nez v0, :stock_behavior
        invoke-static {}, $getter
        move-result v0
        if-eqz v0, :stock_behavior
        sget-object v0, $disabled
        $write
        const/4 v0, 0x0
        return v0
        """.trimIndent(),
        ExternalLabel("stock_behavior", getInstruction(0)),
    )
    return true
}

internal fun Method.hasCallTo(methodRef: String): Boolean =
    code().any { (it.ref() as? MethodReference)?.toString() == methodRef }
