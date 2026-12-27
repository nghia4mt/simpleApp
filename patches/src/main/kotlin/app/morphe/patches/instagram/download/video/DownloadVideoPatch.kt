package app.morphe.patches.instagram.download.video

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.DOWNLOAD_OPTION
import app.morphe.patches.instagram.download.OPTION_TYPE
import app.morphe.patches.instagram.download.accessesModelField
import app.morphe.patches.instagram.download.playerQueriesPatch
import app.morphe.patches.instagram.download.replaceMediaStub
import app.morphe.patches.instagram.download.resolveDownloadEligibilityCheck
import app.morphe.patches.instagram.download.resolvedModels
import app.morphe.patches.instagram.download.wireCarouselBridge
import app.morphe.patches.instagram.download.wireCoreMediaBridges
import app.morphe.patches.instagram.download.wireImageBridges
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_EXTENSION_PACKAGE
import app.morphe.patches.instagram.shared.branchTarget
import app.morphe.patches.instagram.shared.enableInstagramStatus
import app.morphe.patches.instagram.shared.fieldRef
import app.morphe.patches.instagram.shared.invokeRegisters
import app.morphe.patches.instagram.shared.localRegisterCount
import app.morphe.patches.instagram.shared.methodRef
import app.morphe.patches.instagram.shared.mutableCopy
import app.morphe.patches.instagram.shared.originalClassName
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.ref
import app.morphe.patches.instagram.shared.requireInstagramStatus
import app.morphe.patches.instagram.shared.writesRegister
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.RegisterLiveness
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.classDefForEachReferencing
import app.morphe.util.executeBytecode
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
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH_NAME = "Download any video"
private const val VIDEO_DOWNLOAD_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/download/VideoDownload;"
private const val OFFER_VIDEO = "$VIDEO_DOWNLOAD_CLASS->offer(Ljava/lang/Object;Ljava/util/ArrayList;)V"
private const val OWN_POST = "$VIDEO_DOWNLOAD_CLASS->ownPost(ILjava/lang/Object;)I"
private const val OWN_POST_ROW = "$VIDEO_DOWNLOAD_CLASS->ownPostRow(ILjava/lang/Object;)I"
private const val ALLOW_SHORT = "$VIDEO_DOWNLOAD_CLASS->allow(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;"
private const val SAVE_VIDEO = "$VIDEO_DOWNLOAD_CLASS->save(Ljava/lang/Object;Ljava/lang/Object;Landroid/app/Activity;)Z"

private const val FEED_HELPER_NAME = "MediaOptionsOverflowHelper"
private const val WHY_OPTION = "$OPTION_TYPE->WHY_AM_I_SEEING_THIS:$OPTION_TYPE"
private const val REPORT_OPTION = "$OPTION_TYPE->REPORT:$OPTION_TYPE"
private const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"
private const val ARRAY_LIST = "Ljava/util/ArrayList;"
private const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"
private const val CONTEXT = "Landroid/content/Context;"
private const val RESOURCES = "Landroid/content/res/Resources;"
private const val GET_RESOURCES = "$CONTEXT->getResources()$RESOURCES"
private const val GET_STRING = "$RESOURCES->getString(I)Ljava/lang/String;"
private const val STRING = "Ljava/lang/String;"
private const val LIST = "Ljava/util/List;"

private val STATIC_CALLS = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
private val COPY_OPCODES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)
private val ZERO_LOADS = setOf(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST)
private val PAYLOAD_OPS = setOf(Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH, Opcode.FILL_ARRAY_DATA)

private data class OthersRowInfo(
    val at: Int,
    val rowsReg: Int,
    val stateType: String,
    val adder: MethodReference,
    val kind: FieldReference,
    val contextField: FieldReference,
    val labelResId: Int,
)

private data class RowShapeInfo(
    val rowType: String,
    val constructor: MethodReference,
    val optionField: FieldReference,
    val labelField: FieldReference,
    val kindField: FieldReference,
    val flagField: FieldReference,
    val fenceField: FieldReference?,
    val fenceValue: Int,
    val addRef: MethodReference,
    val addInvokeOp: String,
)

private data class OwnPostGate(val resultAt: Int, val answerReg: Int, val gateAt: Int, val flagReg: Int)

private data class PageReadSite(val lookupName: String, val indexField: FieldReference?)

private fun Method.callsMethod(target: Method): Boolean = readOnlyInstructions().any { insn ->
    val ref = insn.methodRef() ?: return@any false
    ref.definingClass == target.definingClass &&
        ref.name == target.name &&
        ref.returnType == target.returnType &&
        ref.parameterTypes.map(CharSequence::toString) == target.parameterTypes.map(CharSequence::toString)
}

private fun Instruction.callsMethod(target: Method): Boolean {
    val ref = methodRef() ?: return false
    return ref.definingClass == target.definingClass &&
        ref.name == target.name &&
        ref.returnType == target.returnType &&
        ref.parameterTypes.map(CharSequence::toString) == target.parameterTypes.map(CharSequence::toString)
}

private fun Instruction.isConditionalOrGoto(): Boolean =
    this is OffsetInstruction && opcode !in PAYLOAD_OPS

private fun Instruction.readsLabel(outlined: (MethodReference) -> Method?): Boolean {
    val call = methodRef() ?: return false
    if (call.toString() == GET_STRING) return true
    if (opcode !in STATIC_CALLS || call.returnType != STRING ||
        call.parameterTypes.map(CharSequence::toString) != listOf(RESOURCES, "I")
    ) {
        return false
    }
    val body = outlined(call) ?: return false
    val regCount = body.implementation?.registerCount ?: return false
    val code = body.readOnlyInstructions().filter { it.opcode != Opcode.NOP }
    val readIdx = code.indices.singleOrNull { code[it].methodRef()?.toString() == GET_STRING } ?: return false
    val resReg = (code.getOrNull(readIdx + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction)
        ?.registerA ?: return false
    val last = code.lastOrNull() ?: return false
    return AccessFlags.STATIC.isSet(body.accessFlags) &&
        code[readIdx].invokeRegisters() == listOf(regCount - 2, regCount - 1) &&
        code.none { it is OffsetInstruction } &&
        (readIdx + 2 until code.size - 1).none { code[it].writesRegister(resReg) } &&
        last.opcode == Opcode.RETURN_OBJECT &&
        (last as OneRegisterInstruction).registerA == resReg
}

private fun Method.answersFalseWhenLastParamZero(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) && !AccessFlags.PRIVATE.isSet(accessFlags) && !AccessFlags.FINAL.isSet(accessFlags)) {
        return false
    }
    val regCount = implementation?.registerCount ?: return false
    val code = readOnlyInstructions()
    val firstJump = code.indexOfFirst { it is OffsetInstruction }
    if (firstJump < 0 || code[firstJump].opcode != Opcode.IF_EQZ) return false
    if ((code[firstJump] as OneRegisterInstruction).registerA != regCount - 1) return false
    val landed = branchTarget(firstJump)
    if (landed <= firstJump) return false
    val zeroReg = (code.getOrNull(landed) as? OneRegisterInstruction)
        ?.takeIf { code[landed].opcode in ZERO_LOADS && (code[landed] as NarrowLiteralInstruction).narrowLiteral == 0 }
        ?.registerA ?: return false
    val ret = code.getOrNull(landed + 1) ?: return false
    return ret.opcode == Opcode.RETURN && (ret as OneRegisterInstruction).registerA == zeroReg
}

private fun Method.findOthersRow(
    eligible: Method,
    outlined: (MethodReference) -> Method?,
): OthersRowInfo {
    val code = readOnlyInstructions()
    val where = "$definingClass->$name"
    val rowAt = code.indices.singleOrNull {
        code[it].opcode == Opcode.SGET_OBJECT && code[it].fieldRef()?.toString() == DOWNLOAD_OPTION
    } ?: throw PatchException("$PATCH_NAME: $where does not load Download once")
    val checkAt = code.indices.singleOrNull { code[it].callsMethod(eligible) }
        ?: throw PatchException("$PATCH_NAME: $where does not call download check once")
    val addIdx = (rowAt + 1 until code.size).firstOrNull { idx ->
        val call = code[idx].methodRef() ?: return@firstOrNull false
        val params = call.parameterTypes.map(CharSequence::toString)
        code[idx].opcode in STATIC_CALLS &&
            call.returnType == "V" &&
            OPTION_TYPE in params &&
            CHAR_SEQUENCE in params &&
            ARRAY_LIST in params &&
            call.definingClass in params
    } ?: throw PatchException("$PATCH_NAME: $where never adds Download row")

    val adder = code[addIdx].methodRef()!!
    val stateType = adder.definingClass
    val params = adder.parameterTypes.map(CharSequence::toString)

    val jumpAfterAdd = (addIdx + 1 until code.size).firstOrNull { code[it].isConditionalOrGoto() }
        ?.takeIf { it == addIdx + 1 && code[it].opcode in setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32) }
    val othersAt = if (jumpAfterAdd != null) {
        addIdx + 2
    } else {
        val ownerBranch = (checkAt - 1 downTo 0).firstOrNull {
            code[it].isConditionalOrGoto() && branchTarget(it) > addIdx
        } ?: throw PatchException("$PATCH_NAME: could not locate others branch after Download in $where")
        branchTarget(ownerBranch)
    }

    val incoming = code.indices.filter { code[it].isConditionalOrGoto() && branchTarget(it) == othersAt }
    if (incoming.isEmpty() || incoming.any { it > checkAt }) {
        throw PatchException("$PATCH_NAME: branch into others rows in $where is invalid")
    }

    val block = rowAt..addIdx
    val kind = block.mapNotNull { code[it].takeIf { i -> i.opcode == Opcode.SGET_OBJECT }?.fieldRef() }
        .singleOrNull { it.type in params && it.type != OPTION_TYPE }
        ?: throw PatchException("$PATCH_NAME: expected one row kind in $where")
    val contextField = block.mapNotNull { code[it].takeIf { i -> i.opcode == Opcode.IGET_OBJECT }?.fieldRef() }
        .singleOrNull { it.definingClass == stateType && it.type == CONTEXT }
        ?: throw PatchException("$PATCH_NAME: expected one Context field in $where")
    val labelReadIdx = block.singleOrNull { code[it].readsLabel(outlined) }
        ?: throw PatchException("$PATCH_NAME: expected one label string read in $where")
    val resIdReg = code[labelReadIdx].invokeRegisters()[1]
    val labelResId = (labelReadIdx - 1 downTo rowAt)
        .firstOrNull { code[it].writesRegister(resIdReg) }
        ?.let { code[it] as? NarrowLiteralInstruction }
        ?.narrowLiteral
        ?: throw PatchException("$PATCH_NAME: label resource id is not constant in $where")

    val useIdx = (othersAt until code.size).firstOrNull { idx ->
        val p = code[idx].methodRef()?.parameterTypes?.map(CharSequence::toString) ?: return@firstOrNull false
        code[idx].opcode in STATIC_CALLS && stateType in p && ARRAY_LIST in p
    } ?: throw PatchException("$PATCH_NAME: no row adder after Download in $where")
    val useParams = code[useIdx].methodRef()!!.parameterTypes.map(CharSequence::toString)
    val rowsReg = code[useIdx].invokeRegisters()[useParams.indexOf(ARRAY_LIST)]
    if (rowsReg > 15 || (othersAt until useIdx).any { code[it].writesRegister(rowsReg) }) {
        throw PatchException("$PATCH_NAME: row list register v$rowsReg is unsafe in $where")
    }
    return OthersRowInfo(othersAt, rowsReg, stateType, adder, kind, contextField, labelResId)
}

private fun Method.findOwnPostGate(
    eligible: Method,
    others: OthersRowInfo,
    outlined: (MethodReference) -> Method?,
): OwnPostGate {
    val code = readOnlyInstructions()
    val where = "$definingClass->$name"
    val checkAt = code.indices.singleOrNull { code[it].callsMethod(eligible) }
        ?: throw PatchException("$PATCH_NAME: $where does not call download check once")
    val resultAt = checkAt + 1
    if (code.getOrNull(resultAt)?.opcode != Opcode.MOVE_RESULT) {
        throw PatchException("$PATCH_NAME: $where discards check result")
    }
    val answerReg = (code[resultAt] as OneRegisterInstruction).registerA
    val branchAfterCheck = code.getOrNull(resultAt + 1)
    if (branchAfterCheck?.opcode != Opcode.IF_EQZ ||
        (branchAfterCheck as OneRegisterInstruction).registerA != answerReg
    ) {
        throw PatchException("$PATCH_NAME: $where does not branch on check result")
    }

    val gateAt = (resultAt + 2 until code.size).firstOrNull { idx ->
        code[idx] is OffsetInstruction ||
            (code[idx].opcode == Opcode.IGET_BOOLEAN && code[idx].fieldRef()?.definingClass == others.stateType)
    }?.takeIf { code[it].opcode == Opcode.IGET_BOOLEAN }
        ?: throw PatchException("$PATCH_NAME: missing state flag read in $where")
    val flagReg = (code[gateAt] as TwoRegisterInstruction).registerA
    val branchAt = (gateAt + 1 until code.size).firstOrNull {
        code[it] is OffsetInstruction || code[it].writesRegister(flagReg)
    }
    val rowAt = when {
        branchAt == null -> -1
        code[branchAt].opcode == Opcode.IF_EQZ && (code[branchAt] as OneRegisterInstruction).registerA == flagReg -> {
            val landed = branchTarget(branchAt).takeIf { it > branchAt } ?: -1
            if (landed > 0 && code[landed].opcode == Opcode.IF_NEZ) {
                val cleared = (code[landed] as OneRegisterInstruction).registerA
                val setIdx = (branchAt - 1 downTo gateAt + 1).firstOrNull { code[it].writesRegister(cleared) }
                val isZero = setIdx != null &&
                    code[setIdx].opcode in ZERO_LOADS &&
                    (code[setIdx] as NarrowLiteralInstruction).narrowLiteral == 0
                if (isZero && branchTarget(landed) > landed + 1) landed + 1 else landed
            } else {
                landed
            }
        }
        else -> {
            val asked = code.getOrNull(gateAt + 1)?.methodRef()
            val ans = (code.getOrNull(gateAt + 2)?.takeIf { it.opcode == Opcode.MOVE_RESULT } as? OneRegisterInstruction)?.registerA
            val skip = code.getOrNull(gateAt + 3)
            if (asked != null &&
                asked.returnType == "Z" &&
                asked.parameterTypes.lastOrNull()?.toString() == "Z" &&
                code[gateAt + 1].invokeRegisters().lastOrNull() == flagReg &&
                ans != null &&
                skip?.opcode == Opcode.IF_NEZ &&
                (skip as OneRegisterInstruction).registerA == ans &&
                branchTarget(gateAt + 3) > gateAt + 4 &&
                outlined(asked)?.answersFalseWhenLastParamZero() == true
            ) {
                gateAt + 4
            } else {
                -1
            }
        }
    }
    if (rowAt < 0 || rowAt >= others.at ||
        code[rowAt].opcode != Opcode.SGET_OBJECT ||
        code[rowAt].fieldRef()?.toString() != DOWNLOAD_OPTION
    ) {
        throw PatchException("$PATCH_NAME: own-post flag does not lead to Download row in $where")
    }
    if (answerReg > 15 || flagReg > 15) {
        throw PatchException("$PATCH_NAME: own-post registers exceed v15 in $where")
    }
    return OwnPostGate(resultAt, answerReg, gateAt, flagReg)
}

private fun BytecodePatchContext.resolveRowShape(others: OthersRowInfo): RowShapeInfo {
    val adder = others.adder
    val adderMethod = classDefByOrNull(adder.definingClass)?.methods?.singleOrNull {
        it.name == adder.name &&
            it.returnType == adder.returnType &&
            it.parameterTypes.map(CharSequence::toString) == adder.parameterTypes.map(CharSequence::toString)
    } ?: throw PatchException("$PATCH_NAME: missing row adder $adder")
    val body = adderMethod.readOnlyInstructions()
    val addIdx = body.indices.firstOrNull {
        body[it].opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_INTERFACE) &&
            body[it].methodRef()?.name == "add"
    } ?: throw PatchException("$PATCH_NAME: row adder never adds row")
    val addRef = body[addIdx].methodRef()!!
    val rowReg = body[addIdx].invokeRegisters().getOrNull(1)
        ?.takeIf { addRef.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;") }
        ?: throw PatchException("$PATCH_NAME: unexpected list add in $adder")
    val madeIdx = (addIdx - 1 downTo 0).firstOrNull { body[it].writesRegister(rowReg) }
        ?.takeIf { body[it].opcode == Opcode.NEW_INSTANCE }
        ?: throw PatchException("$PATCH_NAME: row is not newly instantiated in $adder")
    val rowType = (body[madeIdx].ref() as TypeReference).type
    val ctor = body.getOrNull(madeIdx + 1)?.takeIf {
        it.opcode == Opcode.INVOKE_DIRECT &&
            it.invokeRegisters() == listOf(rowReg) &&
            it.methodRef()?.name == "<init>" &&
            it.methodRef()?.parameterTypes?.isEmpty() == true
    }?.methodRef() ?: throw PatchException("$PATCH_NAME: unexpected row constructor in $adder")

    val sets = (madeIdx + 2 until addIdx).mapNotNull { idx ->
        val insn = body[idx]
        if (insn.opcode != Opcode.IPUT_OBJECT && insn.opcode != Opcode.IPUT_BOOLEAN) return@mapNotNull null
        val field = insn.fieldRef() ?: return@mapNotNull null
        if ((insn as TwoRegisterInstruction).registerB == rowReg && field.definingClass == rowType) field else null
    }
    fun fieldOfType(t: String) = sets.singleOrNull { it.type == t }
        ?: throw PatchException("$PATCH_NAME: missing $t field write on $rowType")

    val fence = (madeIdx + 2 until addIdx).filter { body[it].opcode == Opcode.SPUT }.singleOrNull()
    val fenceValue = fence?.let { at ->
        val reg = (body[at] as OneRegisterInstruction).registerA
        (at - 1 downTo madeIdx).firstOrNull { body[it].writesRegister(reg) }
            ?.let { body[it] as? NarrowLiteralInstruction }
            ?.narrowLiteral
            ?: throw PatchException("$PATCH_NAME: non-constant static fence in $adder")
    } ?: 0
    val fenceField = fence?.let { body[it].fieldRef() }
    val addOp = if (body[addIdx].opcode == Opcode.INVOKE_INTERFACE) "invoke-interface" else "invoke-virtual"
    return RowShapeInfo(
        rowType,
        ctor,
        fieldOfType(OPTION_TYPE),
        fieldOfType(CHAR_SEQUENCE),
        fieldOfType(others.kind.type),
        fieldOfType("Z"),
        fenceField,
        fenceValue,
        addRef,
        addOp,
    )
}

private fun BytecodePatchContext.resolveHelperLambdaField(
    builder: Method,
    helperType: String,
): Pair<Int, FieldReference> {
    val isStatic = AccessFlags.STATIC.isSet(builder.accessFlags)
    val lambdaType = if (isStatic) builder.parameterTypes.firstOrNull()?.toString() else builder.definingClass
    val code = builder.readOnlyInstructions()
    val fields = code.indices.mapNotNull { idx ->
        if (code[idx].opcode != Opcode.CHECK_CAST || (code[idx].ref() as? TypeReference)?.type != helperType) {
            return@mapNotNull null
        }
        var reg = (code[idx] as OneRegisterInstruction).registerA
        var readIdx = idx - 1
        val copy = code.getOrNull(readIdx)
        if (copy != null && copy.opcode in COPY_OPCODES && (copy as TwoRegisterInstruction).registerA == reg) {
            reg = copy.registerB
            readIdx--
        }
        val read = code.getOrNull(readIdx) ?: return@mapNotNull null
        val field = read.fieldRef() ?: return@mapNotNull null
        if (read.opcode == Opcode.IGET_OBJECT &&
            field.definingClass == lambdaType &&
            (read as TwoRegisterInstruction).registerA == reg
        ) {
            field
        } else {
            null
        }
    }.distinctBy { it.toString() }
    val field = fields.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one lambda field holding $helperType, found ${fields.size}")
    val regCount = builder.implementation?.registerCount ?: 0
    val paramWords = builder.parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 } +
        if (isStatic) 0 else 1
    return (regCount - paramWords) to field
}

private fun loadHelperAt(
    builder: Method,
    index: Int,
    lambdaReg: Int,
    lambdaField: FieldReference,
    keep: Set<Int>,
): Pair<Int, String> {
    val flow = ControlFlow.of(builder)
    val code = flow.instructions
    val reached = BooleanArray(code.size)
    val queue = ArrayDeque<Int>()
    code.indices.filter { code[it].writesRegister(lambdaReg) }.forEach { idx ->
        (flow.normal[idx] + flow.exceptional[idx]).forEach { queue += it }
    }
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        if (!reached[cur]) {
            reached[cur] = true
            (flow.normal[cur] + flow.exceptional[cur]).forEach { queue += it }
        }
    }
    if (reached[index]) {
        throw PatchException("$PATCH_NAME: lambda register overwritten before $index in ${builder.name}")
    }
    val live = RegisterLiveness.of(builder).liveInto(index)
    val free = (0..15).firstOrNull { it !in live && it !in keep && it != lambdaReg }
        ?: throw PatchException("$PATCH_NAME: no free register <= v15 at $index in ${builder.name}")
    return free to "move-object/from16 v$free, v$lambdaReg\niget-object v$free, v$free, $lambdaField"
}

private fun BytecodePatchContext.resolvePostGetter(helper: ClassDef, mediaType: String): Method {
    val getters = helper.methods.filter { m ->
        AccessFlags.STATIC.isSet(m.accessFlags) &&
            m.returnType == mediaType &&
            m.parameterTypes.map(CharSequence::toString) == listOf(helper.type) &&
            m.readOnlyInstructions().any { it.fieldRef()?.definingClass == helper.type }
    }
    return getters.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one post getter on ${helper.type}, found ${getters.size}")
}

private fun BytecodePatchContext.applyVideoDownloadHooks() {
    val models = resolvedModels()
    val mediaType = models.media
    val mediaHelpersType = models.mediaHelpers
    val eligible = resolveDownloadEligibilityCheck(PATCH_NAME)

    val helpers = mutableListOf<ClassDef>()
    val loaders = mutableListOf<Method>()
    val shortLists = mutableListOf<Method>()
    val pageReads = mutableListOf<PageReadSite>()

    classDefForEachReferencing(
        types = listOf(OPTION_TYPE, mediaHelpersType, mediaType),
        names = listOf("DOWNLOAD", "WHY_AM_I_SEEING_THIS", "REPORT"),
    ) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        if (cls.originalClassName() == FEED_HELPER_NAME) helpers += cls
        for (method in cls.methods) {
            val code = method.readOnlyInstructions()
            if (code.any { it.opcode == Opcode.SGET_OBJECT && it.fieldRef()?.toString() == DOWNLOAD_OPTION } &&
                method.callsMethod(eligible)
            ) {
                loaders += method
            }
            if (AccessFlags.STATIC.isSet(method.accessFlags) &&
                method.returnType == LIST &&
                method.parameterTypes.map(CharSequence::toString) == listOf("Z")
            ) {
                val refs = code.mapNotNull { it.fieldRef()?.toString() }
                if (WHY_OPTION in refs && REPORT_OPTION in refs) {
                    shortLists += method
                }
            }
            if (cls.type != mediaHelpersType) {
                code.forEachIndexed { idx, insn ->
                    val call = insn.methodRef() ?: return@forEachIndexed
                    if (insn.opcode in STATIC_CALLS &&
                        call.definingClass == mediaHelpersType &&
                        call.returnType == mediaType &&
                        call.parameterTypes.map(CharSequence::toString) == listOf(mediaType, "I")
                    ) {
                        val indexReg = insn.invokeRegisters()[1]
                        val read = (idx - 1 downTo maxOf(0, idx - 4))
                            .firstOrNull { code[it].writesRegister(indexReg) }
                            ?.let { code[it].takeIf { step -> step.opcode == Opcode.IGET } }
                            ?.fieldRef()
                        pageReads += PageReadSite(call.name, read)
                    }
                }
            }
        }
    }

    val helper = helpers.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one $FEED_HELPER_NAME, found ${helpers.size}")
    val stateTypes = helper.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) }.mapTo(HashSet()) { it.type }
    val builder = loaders.singleOrNull { m ->
        m.readOnlyInstructions().any { insn ->
            val call = insn.methodRef() ?: return@any false
            val params = call.parameterTypes.map(CharSequence::toString)
            insn.opcode in STATIC_CALLS &&
                call.returnType == "V" &&
                call.definingClass in stateTypes &&
                OPTION_TYPE in params &&
                CHAR_SEQUENCE in params &&
                ARRAY_LIST in params
        }
    } ?: throw PatchException("$PATCH_NAME: expected one feed menu builder")

    val outlined = { call: MethodReference ->
        classDefByOrNull(call.definingClass)?.methods?.firstOrNull { m ->
            m.name == call.name &&
                m.returnType == call.returnType &&
                m.parameterTypes.map(CharSequence::toString) == call.parameterTypes.map(CharSequence::toString)
        }
    }
    val others = builder.findOthersRow(eligible, outlined)
    val own = builder.findOwnPostGate(eligible, others, outlined)
    val rowShape = resolveRowShape(others)
    val (lambdaReg, lambdaField) = resolveHelperLambdaField(builder, helper.type)
    val stateField = helper.fields.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == others.stateType
    } ?: throw PatchException("$PATCH_NAME: missing state field on ${helper.type}")
    val mediaGetter = resolvePostGetter(helper, mediaType)
    val menuHandler = helper.methods.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.returnType == "V" &&
            it.parameterTypes.map(CharSequence::toString) == listOf(OPTION_TYPE)
    } ?: throw PatchException("$PATCH_NAME: missing option handler on ${helper.type}")
    val activityField = helper.fields.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == FRAGMENT_ACTIVITY
    } ?: throw PatchException("$PATCH_NAME: missing FragmentActivity field on ${helper.type}")

    val shortList = shortLists.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one short feed menu list, found ${shortLists.size}")
    val shortCode = shortList.readOnlyInstructions()
    val shortReturns = shortCode.indices.filter { shortCode[it].opcode == Opcode.RETURN_OBJECT }
    if (shortReturns.isEmpty() || shortList.localRegisterCount() < 2) {
        throw PatchException("$PATCH_NAME: short feed menu list cannot be hooked")
    }
    if (shortReturns.any { (shortCode[it] as OneRegisterInstruction).registerA > 15 }) {
        throw PatchException("$PATCH_NAME: short feed menu return register > v15")
    }

    // Resolve carousel page index field via wireCarouselBridge
    val carouselGetter = wireCarouselBridge(PATCH_NAME)
    val helperClass = classDefByOrNull(mediaHelpersType)
        ?: throw PatchException("$PATCH_NAME: missing $mediaHelpersType")
    val carouselLookup = helperClass.methods.singleOrNull {
        AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.returnType == mediaType &&
            it.parameterTypes.map(CharSequence::toString) == listOf(mediaType, "I") &&
            it.accessesModelField(this, carouselGetter)
    } ?: throw PatchException("$PATCH_NAME: missing carousel page lookup on $mediaHelpersType")

    fun menuStateField(type: String) = helper.fields.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == type
    }
    val rankedFields = pageReads
        .filter { it.lookupName == carouselLookup.name }
        .mapNotNull { it.indexField }
        .filter { it.type == "I" && menuStateField(it.definingClass) != null }
        .groupBy { it.toString() }
        .values
        .sortedByDescending { it.size }
    val pageIndexField = rankedFields.firstOrNull()?.firstOrNull()
        ?: throw PatchException("$PATCH_NAME: could not identify carousel index field")
    val itemStateField = menuStateField(pageIndexField.definingClass)!!

    val helperLoads = listOf(
        others.at to loadHelperAt(builder, others.at, lambdaReg, lambdaField, setOf(others.rowsReg)),
        (own.gateAt + 1) to loadHelperAt(builder, own.gateAt + 1, lambdaReg, lambdaField, setOf(own.flagReg)),
        (own.resultAt + 1) to loadHelperAt(builder, own.resultAt + 1, lambdaReg, lambdaField, setOf(own.answerReg)),
    )

    val mutableHandler = menuHandler.mutableCopy(this)
    if (mutableHandler.localRegisterCount() < 3) {
        throw PatchException("$PATCH_NAME: feed menu handler needs at least 3 local registers")
    }

    // Wire InstagramMedia bridges
    wireCoreMediaBridges(PATCH_NAME)
    wireImageBridges(PATCH_NAME)

    replaceMediaStub(
        PATCH_NAME,
        "feedMenuMedia",
        listOf("Ljava/lang/Object;"),
        "Ljava/lang/Object;",
        2,
        """
            check-cast p0, ${helper.type}
            invoke-static { p0 }, ${helper.type}->${mediaGetter.name}(${helper.type})$mediaType
            move-result-object p0
            return-object p0
        """,
        this,
    )
    replaceMediaStub(
        PATCH_NAME,
        "feedMenuItemState",
        listOf("Ljava/lang/Object;"),
        "Ljava/lang/Object;",
        2,
        """
            check-cast p0, ${helper.type}
            iget-object p0, p0, ${helper.type}->${itemStateField.name}:${itemStateField.type}
            return-object p0
        """,
        this,
    )
    replaceMediaStub(
        PATCH_NAME,
        "carouselIndex",
        listOf("Ljava/lang/Object;"),
        "I",
        2,
        """
            check-cast p0, ${pageIndexField.definingClass}
            iget p0, p0, $pageIndexField
            return p0
        """,
        this,
    )
    val fenceSmali = rowShape.fenceField?.let { "const v2, ${rowShape.fenceValue}\nsput v2, $it" }.orEmpty()
    replaceMediaStub(
        PATCH_NAME,
        "addDownloadRow",
        listOf("Ljava/lang/Object;", ARRAY_LIST),
        "V",
        6,
        """
            new-instance v1, ${rowShape.rowType}
            invoke-direct { v1 }, ${rowShape.constructor}
            sget-object v2, $DOWNLOAD_OPTION
            iput-object v2, v1, ${rowShape.optionField}
            check-cast p0, ${helper.type}
            iget-object v0, p0, ${helper.type}->${stateField.name}:${stateField.type}
            iget-object v2, v0, ${others.contextField}
            invoke-virtual { v2 }, $GET_RESOURCES
            move-result-object v2
            const v3, ${others.labelResId}
            invoke-virtual { v2, v3 }, $GET_STRING
            move-result-object v2
            iput-object v2, v1, ${rowShape.labelField}
            sget-object v2, ${others.kind}
            iput-object v2, v1, ${rowShape.kindField}
            const/4 v2, 0x0
            iput-boolean v2, v1, ${rowShape.flagField}
            $fenceSmali
            ${rowShape.addInvokeOp} { p1, v1 }, ${rowShape.addRef}
            return-void
        """,
        this,
    )

    // Hook short menu list
    val mutableShort = shortList.mutableCopy(this)
    for (idx in shortReturns.asReversed()) {
        val listReg = (shortCode[idx] as OneRegisterInstruction).registerA
        val spare = if (listReg == 0) 1 else 0
        mutableShort.addInstructionsAtControlFlowLabel(
            idx,
            """
                sget-object v$spare, $DOWNLOAD_OPTION
                invoke-static { v$listReg, v$spare }, $ALLOW_SHORT
                move-result-object v$listReg
            """.trimIndent(),
        )
    }

    // Hook feed menu builder highest index first
    val mutableBuilder = builder.mutableCopy(this)
    val sortedPatches = listOf(
        others.at to { reg: Int, load: String ->
            mutableBuilder.addInstructionsAtControlFlowLabel(
                others.at,
                "$load\ninvoke-static { v$reg, v${others.rowsReg} }, $OFFER_VIDEO",
            )
        },
        (own.gateAt + 1) to { reg: Int, load: String ->
            mutableBuilder.addInstructions(
                own.gateAt + 1,
                "$load\ninvoke-static { v${own.flagReg}, v$reg }, $OWN_POST_ROW\nmove-result v${own.flagReg}",
            )
        },
        (own.resultAt + 1) to { reg: Int, load: String ->
            mutableBuilder.addInstructions(
                own.resultAt + 1,
                "$load\ninvoke-static { v${own.answerReg}, v$reg }, $OWN_POST\nmove-result v${own.answerReg}",
            )
        },
    ).zip(helperLoads).sortedByDescending { it.first.first }

    for ((action, loadEntry) in sortedPatches) {
        val (_, applyAt) = action
        val (_, helperPair) = loadEntry
        applyAt(helperPair.first, helperPair.second)
    }

    // Hook tap handler
    mutableHandler.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p1
            sget-object v1, $DOWNLOAD_OPTION
            if-ne v0, v1, :stock_menu
            move-object/from16 v0, p0
            invoke-static { v0 }, ${helper.type}->${mediaGetter.name}(${helper.type})$mediaType
            move-result-object v1
            iget-object v2, v0, ${helper.type}->${activityField.name}:$FRAGMENT_ACTIVITY
            iget-object v0, v0, ${helper.type}->${itemStateField.name}:${itemStateField.type}
            invoke-static { v1, v0, v2 }, $SAVE_VIDEO
            move-result v0
            if-eqz v0, :stock_menu
            return-void
        """.trimIndent(),
        ExternalLabel("stock_menu", mutableHandler.getInstruction(0)),
    )
}

@Suppress("unused")
val downloadVideoPatch = patch(
    name = PATCH_NAME,
    description = "Adds Download to feed posts and carousels to save videos and photos directly.",
    default = true,
) {
    dependsOn(instagramExtensionPatch, playerQueriesPatch)
    compatibleWith(*AppCompatibilities.instagram())

    executeBytecode {
        requireInstagramStatus("downloadVideo")
        applyVideoDownloadHooks()
        enableInstagramStatus("downloadVideo")
    }
}
