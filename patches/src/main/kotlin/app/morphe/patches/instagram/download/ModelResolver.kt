package app.morphe.patches.instagram.download

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.shared.fieldRef
import app.morphe.patches.instagram.shared.instagramLog
import app.morphe.patches.instagram.shared.invokeRegisters
import app.morphe.patches.instagram.shared.loadsLiteral
import app.morphe.patches.instagram.shared.methodRef
import app.morphe.patches.instagram.shared.parameterRegisterNumber
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.ref
import app.morphe.patches.instagram.shared.writesRegister
import app.morphe.util.classDefForEachReferencing
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import java.util.WeakHashMap

internal const val NAMED_MEDIA = "Lcom/instagram/feed/media/Media;"
internal const val NAMED_USER = "Lcom/instagram/user/model/User;"
internal const val NAMED_MEDIA_HELPERS = "Lcom/instagram/feed/media/MediaExtKt;"
internal const val LIVE_TREE = "Lcom/instagram/pando/livetree/LiveTreeJNI;"
internal const val SYNTHETIC_GETTER_PREFIX = "simpleApp$"

private val INSTANCE_WRITES = setOf(
    Opcode.IPUT,
    Opcode.IPUT_WIDE,
    Opcode.IPUT_OBJECT,
    Opcode.IPUT_BOOLEAN,
    Opcode.IPUT_BYTE,
    Opcode.IPUT_CHAR,
    Opcode.IPUT_SHORT,
)

private val BOX_TYPES = mapOf(
    "Z" to "Ljava/lang/Boolean;",
    "I" to "Ljava/lang/Integer;",
    "J" to "Ljava/lang/Long;",
    "D" to "Ljava/lang/Double;",
    "F" to "Ljava/lang/Float;",
)

internal class ResolvedModels(
    val media: String,
    val user: String,
    val mediaHelpers: String,
)

private val cachedModels = WeakHashMap<Any, ResolvedModels>()

internal fun BytecodePatchContext.resolvedModels(): ResolvedModels {
    synchronized(cachedModels) {
        cachedModels[packageMetadata]?.let { return it }
    }
    val media = resolveModelType(NAMED_MEDIA, "XDTMediaDict")
    val user = resolveModelType(NAMED_USER, "XDTUserDict")
    val helpers = resolveMediaHelpers(media)
    return ResolvedModels(media, user, helpers).also {
        synchronized(cachedModels) {
            cachedModels[packageMetadata] = it
        }
    }
}

private fun MethodReference.isLiveTreeCreate(): Boolean =
    definingClass == LIVE_TREE && name == "create"

private fun BytecodePatchContext.resolveModelType(legacyName: String, schemaName: String): String {
    if (classDefByOrNull(legacyName) != null) return legacyName
    val matches = mutableListOf<String>()
    classDefForEachReferencing(types = listOf(LIVE_TREE), strings = listOf(schemaName)) { cls ->
        val hasCreate = cls.methods.any { method ->
            if (method.name != "<init>") return@any false
            val code = method.readOnlyInstructions()
            code.indices.any { idx ->
                (code[idx].ref() as? StringReference)?.string == schemaName &&
                    code.getOrNull(idx + 1)?.methodRef()?.isLiveTreeCreate() == true
            }
        }
        if (hasCreate) matches += cls.type
    }
    val distinct = matches.distinct()
    if (distinct.isEmpty()) return legacyName
    return distinct.singleOrNull()
        ?: throw PatchException("Expected one $schemaName model class, found $distinct")
}

private fun BytecodePatchContext.resolveMediaHelpers(media: String): String {
    if (classDefByOrNull(NAMED_MEDIA_HELPERS) != null) return NAMED_MEDIA_HELPERS
    val matches = mutableListOf<String>()
    classDefForEachReferencing(types = listOf(media)) { cls ->
        val hasPageLookup = cls.methods.any { method ->
            AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.returnType == media &&
                method.parameterTypes.map(CharSequence::toString) == listOf(media, "I") &&
                method.readOnlyInstructions().any {
                    it.methodRef()?.toString() == "Ljava/util/List;->get(I)Ljava/lang/Object;"
                }
        }
        if (hasPageLookup) matches += cls.type
    }
    val distinct = matches.distinct()
    if (distinct.isEmpty()) return NAMED_MEDIA_HELPERS
    return distinct.singleOrNull()
        ?: throw PatchException("Expected one media helper class for $media, found $distinct")
}

internal data class HeldField(
    val holder: FieldReference,
    val value: FieldReference,
)

private fun Instruction.literalValue(): Int? =
    if (opcode in setOf(Opcode.CONST, Opcode.CONST_16, Opcode.CONST_HIGH16, Opcode.CONST_4)) {
        (this as NarrowLiteralInstruction).narrowLiteral
    } else {
        null
    }

private fun Instruction.asksLiveTree(): Boolean =
    methodRef()?.let { it.definingClass == LIVE_TREE && it.name.endsWith("ByHashCode") } == true

private fun Method.isRefreshMethod(type: String): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) &&
        returnType == "V" &&
        parameterTypes.map(CharSequence::toString) == listOf(type, "[I")

private fun Method.isRefreshPart(type: String): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) &&
        returnType == "V" &&
        parameterTypes.map(CharSequence::toString) == listOf(type, "I")

private fun refreshChain(type: String, methods: Iterable<Method>): List<Method> {
    val parts = methods.filter { it.isRefreshPart(type) }.associateBy { it.name }
    val found = methods.filter { it.isRefreshMethod(type) }.toMutableList()
    var cursor = 0
    while (cursor < found.size) {
        val current = found[cursor++]
        for (insn in current.readOnlyInstructions()) {
            if (insn.opcode != Opcode.INVOKE_STATIC && insn.opcode != Opcode.INVOKE_STATIC_RANGE) continue
            val call = insn.methodRef() ?: continue
            if (call.definingClass != type || call.returnType != "V") continue
            if (call.parameterTypes.map(CharSequence::toString) != listOf(type, "I")) continue
            val part = parts[call.name] ?: continue
            if (found.none { it.name == part.name }) found += part
        }
    }
    return found
}

private fun comparedCaseStart(
    code: List<Instruction>,
    addresses: List<Int>,
    keyAt: Int,
    keyReg: Int,
): Int? {
    val branch = code.getOrNull(keyAt + 1) ?: return null
    if (branch.opcode != Opcode.IF_NE && branch.opcode != Opcode.IF_EQ) return null
    val cmp = branch as TwoRegisterInstruction
    if (cmp.registerA != keyReg && cmp.registerB != keyReg) return null
    val targetAddr = addresses[keyAt + 1] + (branch as OffsetInstruction).codeOffset
    val target = code.indices.firstOrNull { addresses[it] == targetAddr } ?: return null
    return if (branch.opcode == Opcode.IF_NE) keyAt + 2 else target
}

private fun Instruction.fieldStoredInHolder(
    holder: String,
    context: BytecodePatchContext,
): FieldReference? {
    if (opcode in INSTANCE_WRITES) {
        return fieldRef()?.takeIf { it.definingClass == holder }
    }
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return null
    val call = methodRef()?.takeIf {
        it.definingClass == holder && it.returnType == "V" && it.parameterTypes.size == 1
    } ?: return null
    val setter = context.classDefByOrNull(holder)?.methods?.singleOrNull { method ->
        method.name == call.name &&
            method.returnType == "V" &&
            method.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
    } ?: return null
    if (AccessFlags.STATIC.isSet(setter.accessFlags)) return null
    val code = setter.readOnlyInstructions()
    if (code.size != 2 || code[0].opcode !in INSTANCE_WRITES || code[1].opcode != Opcode.RETURN_VOID) return null
    val paramReg = setter.parameterRegisterNumber(0)
    val store = code[0] as TwoRegisterInstruction
    if (store.registerA != paramReg || store.registerB != paramReg - 1) return null
    return code[0].fieldRef()?.takeIf { it.definingClass == holder }
}

internal fun BytecodePatchContext.resolveHeldField(type: String, field: String): HeldField? {
    val model = classDefByOrNull(type) ?: return null
    val key = field.hashCode()
    val results = mutableListOf<Pair<Int, HeldField>>()
    for (refresh in refreshChain(type, model.methods)) {
        val code = refresh.readOnlyInstructions()
        if (code.isEmpty()) continue
        val addresses = code.runningFold(0) { acc, i -> acc + i.codeUnits }
        for (at in code.indices) {
            if (code[at].literalValue() != key) continue
            val keyReg = (code[at] as OneRegisterInstruction).registerA
            val compared = comparedCaseStart(code, addresses, at, keyReg)
            val start = compared ?: (at + 1)
            val askAt = (start..minOf(start + 2, code.lastIndex)).firstOrNull { idx ->
                code[idx].asksLiveTree() && code[idx].invokeRegisters().getOrNull(1) == keyReg
            } ?: continue
            if (compared != null && (start until askAt).any { code[it].writesRegister(keyReg) }) continue
            val holderRange = if (compared != null) start until askAt else maxOf(0, at - 4) until at
            val holder = holderRange.map { code[it] }.lastOrNull { step ->
                step.opcode == Opcode.IGET_OBJECT &&
                    step.fieldRef()?.let { it.definingClass == type && it.type != LIVE_TREE } == true
            }?.fieldRef() ?: continue
            val stored = (askAt + 1..code.lastIndex)
                .asSequence()
                .takeWhile { !code[it].asksLiveTree() }
                .firstNotNullOfOrNull { idx -> code[idx].fieldStoredInHolder(holder.type, this) }
                ?: continue
            results += askAt to HeldField(holder, stored)
        }
    }
    return results.distinctBy { it.first }.map { it.second }.singleOrNull()
}

internal fun BytecodePatchContext.synthesizedHeldGetter(
    type: String,
    field: String,
    expectedReturn: String,
): Method? {
    val held = resolveHeldField(type, field) ?: return null
    val stored = held.value.type
    val boxed = BOX_TYPES[stored]
    if (stored != expectedReturn && boxed != expectedReturn) return null
    val getterName = "$SYNTHETIC_GETTER_PREFIX$field"
    val owner = mutableClassDefBy(type)
    owner.methods.firstOrNull {
        it.name == getterName && it.parameterTypes.isEmpty() && it.returnType == expectedReturn
    }?.let { return it }

    val wide = stored == "J" || stored == "D"
    val readOp = when {
        stored.startsWith("L") || stored.startsWith("[") -> "iget-object v0, v0, ${held.value}"
        stored == "Z" -> "iget-boolean v0, v0, ${held.value}"
        wide -> "iget-wide v0, v0, ${held.value}"
        else -> "iget v0, v0, ${held.value}"
    }
    val boxOp = if (stored != expectedReturn) {
        val regs = if (wide) "v0, v1" else "v0"
        "invoke-static { $regs }, $boxed->valueOf($stored)$boxed\nmove-result-object v0"
    } else {
        ""
    }
    val body = listOf(
        "const v0, ${field.hashCode()}",
        "iget-object v0, p0, ${held.holder}",
        readOp,
        boxOp,
        "return-object v0",
    ).filter { it.isNotEmpty() }.joinToString("\n")

    val getter = ImmutableMethod(
        type,
        getterName,
        emptyList(),
        expectedReturn,
        AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
        null,
        null,
        ImmutableMethodImplementation(3, emptyList(), null, null),
    ).toMutable().apply {
        addInstructions(0, body)
    }
    owner.methods.add(getter)
    instagramLog.fine("Synthesized $type->$getterName for held field ${held.holder.name}.${held.value.name}")
    return getter
}

internal fun BytecodePatchContext.resolvePandoGetter(
    patch: String,
    type: String,
    field: String,
    returns: String,
): Method {
    val cls = classDefByOrNull(type)
        ?: throw PatchException("$patch: missing class $type")
    val key = field.hashCode()
    val direct = cls.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.isEmpty() &&
            method.returnType == returns &&
            method.readOnlyInstructions().any { it.loadsLiteral(key) }
    }
    if (direct.isEmpty()) {
        synthesizedHeldGetter(type, field, returns)?.let { return it }
    }
    return direct.singleOrNull() ?: throw PatchException(
        "$patch: expected one getter on $type returning $returns for '$field', found ${direct.size}",
    )
}

internal fun BytecodePatchContext.resolveMediaIdGetter(patch: String, mediaType: String): Method {
    val media = classDefByOrNull(mediaType)
        ?: throw PatchException("$patch: missing class $mediaType")
    fun isCandidate(m: Method) =
        AccessFlags.PUBLIC.isSet(m.accessFlags) &&
            !AccessFlags.STATIC.isSet(m.accessFlags) &&
            m.parameterTypes.isEmpty() &&
            m.returnType == "Ljava/lang/String;"

    val named = media.methods.filter { it.name == "getId" && isCandidate(it) }
    if (named.isNotEmpty()) {
        return named.singleOrNull()
            ?: throw PatchException("$patch: multiple getId() methods on $mediaType")
    }
    val idFieldNames = media.methods.filter { it.name == "<init>" }.mapNotNull { init ->
        val code = init.readOnlyInstructions()
        val createIdx = code.indexOfFirst { it.methodRef()?.isLiveTreeCreate() == true }
        if (createIdx < 0) return@mapNotNull null
        val idReg = code[createIdx].invokeRegisters().getOrNull(1) ?: return@mapNotNull null
        code.drop(createIdx + 1).firstOrNull { step ->
            step.opcode == Opcode.IPUT_OBJECT &&
                (step as TwoRegisterInstruction).registerA == idReg &&
                step.fieldRef()?.let { it.definingClass == mediaType && it.type == "Ljava/lang/String;" } == true
        }?.fieldRef()?.name
    }.toSet()
    val idField = idFieldNames.singleOrNull()
        ?: throw PatchException("$patch: expected one id field on $mediaType, found $idFieldNames")

    val getters = media.methods.filter { method ->
        val code = method.readOnlyInstructions().filter { it.opcode != Opcode.NOP }
        isCandidate(method) &&
            code.size == 2 &&
            code[0].opcode == Opcode.IGET_OBJECT &&
            code[1].opcode == Opcode.RETURN_OBJECT &&
            code[0].fieldRef()?.let { it.definingClass == mediaType && it.name == idField } == true
    }
    return getters.singleOrNull()
        ?: throw PatchException("$patch: expected one id getter on $mediaType, found ${getters.size}")
}

internal fun Method.accessesModelField(context: BytecodePatchContext, getter: Method): Boolean {
    val code = readOnlyInstructions()
    if (code.any { insn ->
            insn.methodRef()?.let {
                it.definingClass == getter.definingClass &&
                    it.name == getter.name &&
                    it.returnType == getter.returnType &&
                    it.parameterTypes.isEmpty()
            } == true
        }
    ) {
        return true
    }
    if (!getter.name.startsWith(SYNTHETIC_GETTER_PREFIX)) return false
    val held = context.resolveHeldField(
        getter.definingClass,
        getter.name.removePrefix(SYNTHETIC_GETTER_PREFIX),
    ) ?: return false
    return code.any { it.fieldRef() == held.value }
}
