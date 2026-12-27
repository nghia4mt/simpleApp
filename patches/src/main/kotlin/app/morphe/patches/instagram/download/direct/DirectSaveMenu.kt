package app.morphe.patches.instagram.download.direct

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_EXTENSION_PACKAGE
import app.morphe.patches.instagram.shared.branchTarget
import app.morphe.patches.instagram.shared.fieldRef
import app.morphe.patches.instagram.shared.freeLocalsAt
import app.morphe.patches.instagram.shared.invokeRegisters
import app.morphe.patches.instagram.shared.jumpTargets
import app.morphe.patches.instagram.shared.loadsLiteral
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.methodRef
import app.morphe.patches.instagram.shared.mutableCopy
import app.morphe.patches.instagram.shared.originalClassName
import app.morphe.patches.instagram.shared.parameterRegister
import app.morphe.patches.instagram.shared.parameterRegisterNumber
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.ref
import app.morphe.util.ControlFlow
import app.morphe.util.classDefForEachReferencing
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val DIRECT_MENU_PATCH = "Direct save menu"
internal const val DIRECT_SAVE_MENU_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/download/DirectSaveMenu;"
internal const val OFFER_DIRECT_SAVE = "$DIRECT_SAVE_MENU_CLASS->offer(ILjava/lang/Object;)Z"
internal const val SAVE_DIRECT = "$DIRECT_SAVE_MENU_CLASS->save(Landroid/content/Context;Ljava/lang/Object;)Z"

private const val MESSAGE_MENU_TRACE = "DirectThreadFragment.showMessageActionDialog"
private const val SAVE_ACTION_NAME = "SaveMedia"
private const val MEDIA_SAVER_NAME = "DirectThreadMediaSaver"
private const val SAVER_CHECK_MSG = "Invalid message contentType: "
private const val USER_SESSION = "Lcom/instagram/common/session/UserSession;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val STRING = "Ljava/lang/String;"

private val COPY_OPCODES = setOf(
    Opcode.MOVE,
    Opcode.MOVE_FROM16,
    Opcode.MOVE_16,
    Opcode.MOVE_OBJECT,
    Opcode.MOVE_OBJECT_FROM16,
    Opcode.MOVE_OBJECT_16,
)

internal class DirectSaverTarget(
    val method: MutableMethod,
    val saverParam: Int,
    val requestParam: Int,
    val messageField: FieldReference,
    val activityField: FieldReference,
    val freeLocals: List<Int>,
)

private fun refuseDirect(why: String): Nothing = throw PatchException("$DIRECT_MENU_PATCH: $why")

private fun BytecodePatchContext.requireDirectSaveMenuStubs() {
    val ext = classDefByOrNull(DIRECT_SAVE_MENU_CLASS)
        ?: refuseDirect("missing $DIRECT_SAVE_MENU_CLASS")
    for (sig in listOf(OFFER_DIRECT_SAVE, SAVE_DIRECT)) {
        val ok = ext.methods.any { m ->
            "${m.definingClass}->${m.name}(${m.parameterTypes.joinToString("")})${m.returnType}" == sig &&
                AccessFlags.PUBLIC.isSet(m.accessFlags) &&
                AccessFlags.STATIC.isSet(m.accessFlags)
        }
        if (!ok) refuseDirect("missing public static $sig")
    }
}

private fun Method.storedBooleanParam(storeIdx: Int): Int {
    val code = readOnlyInstructions()
    if (jumpTargets().any { it <= storeIdx }) {
        refuseDirect("$definingClass constructor branches before storing save flag")
    }
    var reg = (code[storeIdx] as TwoRegisterInstruction).registerA
    for (at in storeIdx - 1 downTo 0) {
        val insn = code[at]
        val written = (insn as? OneRegisterInstruction)?.registerA
        if (!insn.opcode.setsRegister() || written == null || written != reg) continue
        if (insn.opcode !in COPY_OPCODES) {
            refuseDirect("$definingClass constructor does not store save flag directly from a parameter")
        }
        reg = (insn as TwoRegisterInstruction).registerB
    }
    val offset = reg - (implementation?.registerCount ?: 0)
    // Parameter slot relative to registerCount: work from parameterRegisterNumber
    val paramIdx = parameterTypes.indices.firstOrNull { parameterRegisterNumber(it) == reg }
        ?: refuseDirect("$definingClass constructor does not store save flag from a parameter ($offset)")
    return paramIdx
}

private fun findOfferSite(
    method: Method,
    flagParamReg: Int,
    messageType: String,
): Int? {
    val code = method.readOnlyInstructions()
    val setOnes = code.indices.filter {
        code[it].loadsLiteral(1) && (code[it] as OneRegisterInstruction).registerA == flagParamReg
    }
    val setOne = setOnes.singleOrNull() ?: return null
    val askIdx = (0 until setOne).lastOrNull { at ->
        val call = code[at].methodRef()
        code[at].opcode == Opcode.INVOKE_INTERFACE &&
            call?.returnType == "Z" &&
            call.parameterTypes.map(CharSequence::toString) == listOf(USER_SESSION, messageType)
    } ?: return null
    val result = code.getOrNull(askIdx + 1)
    val test = code.getOrNull(askIdx + 2)
    if (result?.opcode != Opcode.MOVE_RESULT ||
        test?.opcode != Opcode.IF_EQZ ||
        (test as OneRegisterInstruction).registerA != (result as OneRegisterInstruction).registerA
    ) {
        return null
    }
    val noBranch = ControlFlow.of(method).normal[askIdx + 2].firstOrNull() ?: return null
    if (!code[noBranch].loadsLiteral(0) || (code[noBranch] as OneRegisterInstruction).registerA != flagParamReg) {
        return null
    }
    return askIdx + 2
}

internal fun BytecodePatchContext.findDirectMessageSaveFlag(): Pair<String, FieldReference> {
    val menus = mutableListOf<Method>()
    classDefForEachReferencing(strings = listOf(MESSAGE_MENU_TRACE)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        cls.methods.filterTo(menus) { it.loadsString(MESSAGE_MENU_TRACE) }
    }
    val menu = menus.singleOrNull()
        ?: refuseDirect("expected one method loading '$MESSAGE_MENU_TRACE', found ${menus.size}")
    val code = menu.readOnlyInstructions()
    val traceAt = code.indices.singleOrNull {
        (code[it].ref() as? StringReference)?.string == MESSAGE_MENU_TRACE
    } ?: refuseDirect("expected one load of '$MESSAGE_MENU_TRACE'")

    val lookupCallIdx = (traceAt + 1 until code.size).firstOrNull { idx ->
        code[idx].opcode in setOf(Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE) &&
            code[idx].methodRef()?.returnType?.startsWith("L") == true &&
            code[idx].methodRef()?.returnType != STRING
    } ?: refuseDirect("could not locate message lookup after '$MESSAGE_MENU_TRACE'")
    val moveResult = code.getOrNull(lookupCallIdx + 1)
    if (moveResult?.opcode != Opcode.MOVE_RESULT_OBJECT) {
        refuseDirect("message lookup discards return value")
    }
    val messageType = code[lookupCallIdx].methodRef()!!.returnType

    val saveActionTypes = mutableSetOf<String>()
    classDefForEachReferencing(strings = listOf(SAVE_ACTION_NAME)) { cls ->
        val hasSingleton = cls.fields.any { AccessFlags.STATIC.isSet(it.accessFlags) && it.type == cls.type }
        val hasToString = cls.methods.any {
            it.name == "toString" && it.returnType == STRING && it.loadsString(SAVE_ACTION_NAME)
        }
        if (hasSingleton && hasToString) saveActionTypes += cls.type
    }
    val actionLoads = code.indices.filter { idx ->
        code[idx].opcode == Opcode.SGET_OBJECT &&
            code[idx].fieldRef()?.let { it.definingClass == it.type && it.type in saveActionTypes } == true
    }
    val actionType = actionLoads.mapTo(HashSet()) { code[it].fieldRef()!!.type }.singleOrNull()
        ?: refuseDirect("expected one SaveMedia action type in message menu, found $saveActionTypes")
    val sites = actionLoads.filter { code[it].fieldRef()!!.type == actionType }

    val modelParams = menu.parameterTypes.map(CharSequence::toString).toSet()
    val flags = mutableSetOf<FieldReference>()
    val flagRegs = mutableSetOf<Int>()
    for (site in sites) {
        var cursor = site - 1
        val branches = mutableListOf<Int>()
        while (cursor >= 0 && (code[cursor].opcode == Opcode.IF_EQZ || code[cursor].opcode == Opcode.IF_NEZ)) {
            branches += cursor--
        }
        val read = code.getOrNull(cursor)
        val field = read?.fieldRef()
        if (read?.opcode == Opcode.IGET_BOOLEAN && field != null && field.definingClass in modelParams) {
            flags += field
            flagRegs += (read as TwoRegisterInstruction).registerA
        }
        val guarded = branches.any {
            code[it].opcode == Opcode.IF_EQZ && (code[it] as OneRegisterInstruction).registerA in flagRegs
        }
        if (!guarded) {
            refuseDirect("SaveMedia at $site is not guarded by model boolean flag")
        }
    }
    val flag = flags.singleOrNull()
        ?: refuseDirect("expected one save flag on message menu model, found ${flags.size}")
    return messageType to flag
}

internal fun BytecodePatchContext.hookDirectSaveMenuOnce() {
    requireDirectSaveMenuStubs()
    val (messageType, flag) = findDirectMessageSaveFlag()
    var alreadyHooked = false
    classDefForEachReferencing(types = listOf(flag.definingClass)) { cls ->
        if (cls.methods.any { m -> m.readOnlyInstructions().any { it.ref()?.toString() == OFFER_DIRECT_SAVE } }) {
            alreadyHooked = true
        }
    }
    if (alreadyHooked) return

    val model = classDefByOrNull(flag.definingClass)
        ?: refuseDirect("missing menu model ${flag.definingClass}")
    val stores = model.methods.filter { it.name == "<init>" }.flatMap { init ->
        val code = init.readOnlyInstructions()
        code.indices
            .filter { code[it].opcode == Opcode.IPUT_BOOLEAN && code[it].fieldRef()?.toString() == flag.toString() }
            .map { init to it }
    }
    val (init, storeIdx) = stores.singleOrNull()
        ?: refuseDirect("expected one constructor storing $flag, found ${stores.size}")
    val paramIdx = init.storedBooleanParam(storeIdx)
    if (init.parameterTypes[paramIdx].toString() != "Z") {
        refuseDirect("$flag is not stored from a boolean parameter")
    }
    val argSlot = init.parameterRegister(paramIdx).removePrefix("p").toInt()
    val initParams = init.parameterTypes.map(CharSequence::toString)

    val offers = mutableListOf<Pair<Method, Int>>()
    classDefForEachReferencing(types = listOf(model.type), names = listOf("<init>")) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        for (method in cls.methods) {
            val code = method.readOnlyInstructions()
            for (at in code.indices) {
                val call = code[at].methodRef() ?: continue
                if ((code[at].opcode == Opcode.INVOKE_DIRECT || code[at].opcode == Opcode.INVOKE_DIRECT_RANGE) &&
                    call.definingClass == model.type &&
                    call.name == "<init>" &&
                    call.parameterTypes.map(CharSequence::toString) == initParams
                ) {
                    val flagReg = code[at].invokeRegisters().getOrNull(argSlot) ?: continue
                    findOfferSite(method, flagReg, messageType)?.let { offers += method to it }
                }
            }
        }
    }
    val (builderMethod, testAt) = offers.distinct().singleOrNull()
        ?: refuseDirect("expected one save offer check for ${model.type}, found ${offers.size}")
    val mutable = builderMethod.mutableCopy(this)
    val testInsn = mutable.getInstruction(testAt) as OneRegisterInstruction
    val askInsn = mutable.getInstruction(testAt - 2)
    val msgReg = askInsn.invokeRegisters()[2]
    val ansReg = testInsn.registerA
    if (ansReg > 15 || msgReg > 15) {
        refuseDirect("save offer registers exceed v15 ($ansReg, $msgReg)")
    }
    if (ansReg == msgReg) {
        refuseDirect("save offer answer shares register with message")
    }
    if (testAt in mutable.jumpTargets()) {
        refuseDirect("branch lands directly on save offer check")
    }
    mutable.addInstructions(
        testAt,
        """
            invoke-static { v$ansReg, v$msgReg }, $OFFER_DIRECT_SAVE
            move-result v$ansReg
        """.trimIndent(),
    )
}

internal fun BytecodePatchContext.findDirectSaver(messageType: String): DirectSaverTarget {
    requireDirectSaveMenuStubs()
    val savers = mutableListOf<ClassDef>()
    classDefForEachReferencing(strings = listOf(SAVER_CHECK_MSG)) { cls ->
        if (cls.originalClassName() == MEDIA_SAVER_NAME || cls.methods.any { it.loadsString(MEDIA_SAVER_NAME) }) {
            savers += cls
        }
    }
    val saver = savers.singleOrNull()
        ?: refuseDirect("expected one $MEDIA_SAVER_NAME holding '$SAVER_CHECK_MSG', found ${savers.size}")
    val statics = saver.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" }
    val checker = statics.singleOrNull { it.loadsString(SAVER_CHECK_MSG) }
        ?: refuseDirect("expected one contentType checker in ${saver.type}")
    val checkerParams = checker.parameterTypes.map(CharSequence::toString)
    val entry = statics.singleOrNull { method ->
        method !== checker &&
            method.parameterTypes.map(CharSequence::toString) == checkerParams &&
            method.readOnlyInstructions().any { insn ->
                insn.methodRef()?.let {
                    it.definingClass == saver.type &&
                        it.name == checker.name &&
                        it.parameterTypes.map(CharSequence::toString) == checkerParams
                } == true
            }
    } ?: refuseDirect("expected one entry calling ${saver.type}->${checker.name}")

    val params = entry.parameterTypes.map(CharSequence::toString)
    val selfParam = params.indices.singleOrNull { params[it] == saver.type }
        ?: refuseDirect("expected one ${saver.type} parameter on saver entry")
    val requestCandidates = params.indices.mapNotNull { idx ->
        val reqCls = classDefByOrNull(params[idx]) ?: return@mapNotNull null
        val field = reqCls.fields.singleOrNull {
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == messageType
        } ?: return@mapNotNull null
        idx to field
    }
    val (requestParam, messageField) = requestCandidates.singleOrNull()
        ?: refuseDirect("expected one request holding $messageType on saver entry")
    val activityField = saver.fields.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == ACTIVITY
    } ?: refuseDirect("expected one Activity field on ${saver.type}")

    val mutable = entry.mutableCopy(this)
    val free = mutable.freeLocalsAt(DIRECT_MENU_PATCH, 0, 2)
    return DirectSaverTarget(mutable, selfParam, requestParam, messageField, activityField, free)
}

internal fun applyDirectSaver(target: DirectSaverTarget) {
    if (target.method.readOnlyInstructions().any { it.ref()?.toString() == SAVE_DIRECT }) return
    val (msgReg, actReg) = target.freeLocals
    target.method.addInstructions(
        0,
        """
            iget-object v$msgReg, ${target.method.parameterRegister(target.requestParam)}, ${target.messageField}
            iget-object v$actReg, ${target.method.parameterRegister(target.saverParam)}, ${target.activityField}
            invoke-static { v$actReg, v$msgReg }, $SAVE_DIRECT
            move-result v$msgReg
            if-eqz v$msgReg, :stock_save
            return-void
        """.trimIndent(),
        ExternalLabel("stock_save", target.method.getInstruction(0)),
    )
}
