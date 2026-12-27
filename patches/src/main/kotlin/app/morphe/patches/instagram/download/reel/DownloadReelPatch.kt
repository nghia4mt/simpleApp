package app.morphe.patches.instagram.download.reel

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.DOWNLOAD_OPTION
import app.morphe.patches.instagram.download.OPTION_TYPE
import app.morphe.patches.instagram.download.playerQueriesPatch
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
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.localRegisterCount
import app.morphe.patches.instagram.shared.methodRef
import app.morphe.patches.instagram.shared.mutableCopy
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.ref
import app.morphe.patches.instagram.shared.requireInstagramStatus
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.ControlFlow
import app.morphe.util.classDefForEachReferencing
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH_NAME = "Download any reel"
private const val REEL_DOWNLOAD_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/download/ReelDownload;"
private const val OFFER_REEL = "$REEL_DOWNLOAD_CLASS->offer(I)I"
private const val WITHHOLD_REEL = "$REEL_DOWNLOAD_CLASS->withhold(I)I"
private const val ADD_TO_REDUCED = "$REEL_DOWNLOAD_CLASS->addTo(Ljava/util/ArrayList;Ljava/lang/Object;)V"
private const val SAVE_REEL = "$REEL_DOWNLOAD_CLASS->save(Ljava/lang/Object;Ljava/lang/Object;Landroid/app/Activity;)Z"

private const val EDITING_TOOLS_QUERY = "ClipsEditingToolsQuery"
private const val REDUCED_SHEET = "ReducedOptionsOverflowBottomSheet"
private const val FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;"

private val BRANCH_OPCODES = setOf(
    Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE,
    Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
)
private val GOTO_OPCODES = setOf(Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32)

private data class ReelGate(val insertAt: Int, val register: Int, val hook: String)

private fun Method.callsMethod(target: Method): Boolean = readOnlyInstructions().any { insn ->
    val ref = insn.methodRef() ?: return@any false
    ref.definingClass == target.definingClass &&
        ref.name == target.name &&
        ref.returnType == target.returnType &&
        ref.parameterTypes.map(CharSequence::toString) == target.parameterTypes.map(CharSequence::toString)
}

private fun Instruction.touchesClass(type: String): Boolean = when (val r = ref()) {
    is FieldReference -> r.definingClass == type
    is MethodReference -> r.definingClass == type
    else -> false
}

private fun Method.buildsReelMenu(helperClass: String, eligible: Method): Boolean {
    if (definingClass == helperClass) return true
    val code = readOnlyInstructions()
    val uses = code.indices.filter { code[it].touchesClass(helperClass) }
    val checkAt = code.indexOfFirst { insn ->
        val ref = insn.methodRef() ?: return@indexOfFirst false
        ref.definingClass == eligible.definingClass &&
            ref.name == eligible.name &&
            ref.returnType == eligible.returnType &&
            ref.parameterTypes.map(CharSequence::toString) == eligible.parameterTypes.map(CharSequence::toString)
    }
    if (uses.isEmpty() || checkAt < 0) return false
    val flow = ControlFlow.of(this)
    val preds = Array(code.size) { mutableListOf<Int>() }
    code.indices.forEach { from ->
        (flow.normal[from] + flow.exceptional[from]).forEach { preds[it] += from }
    }
    fun reachable(start: Int, next: (Int) -> List<Int>): Set<Int> {
        val seen = HashSet<Int>()
        val queue = ArrayDeque(listOf(start))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (seen.add(cur)) next(cur).forEach { queue += it }
        }
        return seen
    }
    val after = reachable(checkAt) { flow.normal[it] + flow.exceptional[it] }
    val before = reachable(checkAt) { preds[it] }
    return uses.any { it in after || it in before }
}

private fun Method.collectDownloadGates(eligible: Method): List<ReelGate> {
    val code = readOnlyInstructions()
    val where = "$definingClass->$name"
    val rowAt = code.indices.singleOrNull {
        code[it].opcode == Opcode.SGET_OBJECT && code[it].fieldRef()?.toString() == DOWNLOAD_OPTION
    } ?: throw PatchException("$PATCH_NAME: $where does not load Download option once")
    val checkAt = code.indices.singleOrNull { idx ->
        val ref = code[idx].methodRef() ?: return@singleOrNull false
        ref.definingClass == eligible.definingClass &&
            ref.name == eligible.name &&
            ref.returnType == eligible.returnType &&
            ref.parameterTypes.map(CharSequence::toString) == eligible.parameterTypes.map(CharSequence::toString)
    } ?: throw PatchException("$PATCH_NAME: $where does not call download check once")
    if (checkAt > rowAt) {
        throw PatchException("$PATCH_NAME: $where calls download check after Download option")
    }

    val skips = (checkAt + 1 until rowAt).filter { idx ->
        val op = code[idx].opcode
        (op in BRANCH_OPCODES || op in GOTO_OPCODES) && branchTarget(idx) > rowAt
    }
    if (skips.none { code[it].opcode == Opcode.IF_EQZ }) {
        throw PatchException("$PATCH_NAME: no branch after download check skips Download in $where")
    }
    return skips.map { idx ->
        val branch = code[idx]
        if (branch.opcode in GOTO_OPCODES) {
            throw PatchException("$PATCH_NAME: unexpected unconditional goto at $idx in $where")
        }
        val reg = (branch as OneRegisterInstruction).registerA
        val resultAt = (idx - 1 downTo checkAt + 1).firstOrNull {
            val insn = code[it]
            insn.opcode == Opcode.MOVE_RESULT && (insn as OneRegisterInstruction).registerA == reg
        } ?: throw PatchException("$PATCH_NAME: missing move-result for branch at $idx in $where")
        val callRef = code.getOrNull(resultAt - 1)?.methodRef()
        if (callRef?.returnType != "Z") {
            throw PatchException("$PATCH_NAME: branch at $idx in $where does not test boolean result")
        }
        val isEligibility = callRef.definingClass == eligible.definingClass &&
            callRef.name == eligible.name &&
            callRef.parameterTypes.map(CharSequence::toString) == eligible.parameterTypes.map(CharSequence::toString)
        when {
            isEligibility && branch.opcode == Opcode.IF_EQZ -> ReelGate(resultAt + 1, reg, OFFER_REEL)
            !isEligibility && branch.opcode == Opcode.IF_NEZ -> ReelGate(resultAt + 1, reg, WITHHOLD_REEL)
            else -> throw PatchException("$PATCH_NAME: unsupported branch gate at $idx in $where")
        }
    }
}

private fun BytecodePatchContext.onlyMethodLoading(literal: String, role: String): Method {
    val matches = mutableListOf<Method>()
    classDefForEachReferencing(strings = listOf(literal)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        cls.methods.filterTo(matches) { method ->
            !(method.parameterTypes.map(CharSequence::toString) == listOf("I") &&
                method.returnType == "Ljava/lang/String;") &&
                method.loadsString(literal)
        }
    }
    return matches.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one $role loading '$literal', found ${matches.size}")
}

private fun BytecodePatchContext.resolveMediaRead(helperClass: String, mediaType: String): String {
    val helper = classDefByOrNull(helperClass)
        ?: throw PatchException("$PATCH_NAME: missing reel menu helper $helperClass")
    val fields = helper.fields.filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == mediaType }
    if (fields.size == 1) {
        return "iget-object v1, v0, $helperClass->${fields.single().name}:$mediaType"
    }
    val getters = helper.methods.filter {
        AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.returnType == mediaType &&
            it.parameterTypes.map(CharSequence::toString) == listOf(helperClass)
    }
    val getter = getters.singleOrNull() ?: throw PatchException(
        "$PATCH_NAME: expected one $mediaType field or static getter on $helperClass",
    )
    return "invoke-static { v0 }, $helperClass->${getter.name}($helperClass)$mediaType\nmove-result-object v1"
}

private fun BytecodePatchContext.applyReelDownloadHooks() {
    val mediaType = resolvedModels().media
    val eligible = resolveDownloadEligibilityCheck(PATCH_NAME)
    val handler = onlyMethodLoading(EDITING_TOOLS_QUERY, "reel menu handler")
    if (AccessFlags.STATIC.isSet(handler.accessFlags) ||
        handler.parameterTypes.firstOrNull()?.toString() != OPTION_TYPE ||
        handler.returnType != "V"
    ) {
        throw PatchException("$PATCH_NAME: reel menu handler ${handler.definingClass}->${handler.name} has unexpected signature")
    }
    val helperClass = handler.definingClass
    val helper = classDefByOrNull(helperClass)
        ?: throw PatchException("$PATCH_NAME: missing $helperClass")
    val activityField = helper.fields.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == FRAGMENT_ACTIVITY
    } ?: throw PatchException("$PATCH_NAME: expected one FragmentActivity field on $helperClass")

    val builders = mutableListOf<Method>()
    classDefForEachReferencing(types = listOf(OPTION_TYPE), names = listOf("DOWNLOAD")) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        for (method in cls.methods) {
            if (method.readOnlyInstructions().any {
                    it.opcode == Opcode.SGET_OBJECT && it.fieldRef()?.toString() == DOWNLOAD_OPTION
                } && method.callsMethod(eligible) && method.buildsReelMenu(helperClass, eligible)
            ) {
                builders += method
            }
        }
    }
    if (builders.isEmpty()) {
        throw PatchException("$PATCH_NAME: no reel menu builder matched")
    }
    val gatesByBuilder = builders.associateWith { it.collectDownloadGates(eligible) }

    val sheetLoader = onlyMethodLoading(REDUCED_SHEET, "reduced reel menu")
    val sheetClass = classDefByOrNull(sheetLoader.definingClass)
        ?: throw PatchException("$PATCH_NAME: missing reduced sheet class ${sheetLoader.definingClass}")
    val sheetCalls = sheetLoader.readOnlyInstructions().mapNotNull { it.methodRef() }
        .filter { it.definingClass == sheetClass.type }
    val reducedListMethod = sheetClass.methods.singleOrNull { m ->
        m.returnType == "Ljava/util/ArrayList;" &&
            sheetCalls.any {
                it.name == m.name &&
                    it.returnType == m.returnType &&
                    it.parameterTypes.map(CharSequence::toString) == m.parameterTypes.map(CharSequence::toString)
            }
    } ?: throw PatchException("$PATCH_NAME: expected one reduced menu list builder on ${sheetClass.type}")

    val reducedCode = reducedListMethod.readOnlyInstructions()
    val reducedReturns = reducedCode.indices.filter { reducedCode[it].opcode == Opcode.RETURN_OBJECT }
    if (reducedReturns.isEmpty() || (reducedListMethod.implementation?.registerCount ?: 0) < 2) {
        throw PatchException("$PATCH_NAME: reduced menu list builder cannot be hooked")
    }
    reducedReturns.forEach { idx ->
        if ((reducedCode[idx] as OneRegisterInstruction).registerA > 15) {
            throw PatchException("$PATCH_NAME: reduced menu return register > v15")
        }
    }

    val mediaReadSmali = resolveMediaRead(helperClass, mediaType)
    val mutableHandler = handler.mutableCopy(this)
    if (mutableHandler.localRegisterCount() < 3) {
        throw PatchException("$PATCH_NAME: reel menu handler needs at least 3 local registers")
    }

    // Apply all mutations after validation succeeds
    for ((builder, gates) in gatesByBuilder) {
        val mutableBuilder = builder.mutableCopy(this)
        for (gate in gates.sortedByDescending { it.insertAt }) {
            val reg = "v${gate.register}"
            val invoke = if (gate.register > 15) {
                "invoke-static/range { $reg .. $reg }, ${gate.hook}"
            } else {
                "invoke-static { $reg }, ${gate.hook}"
            }
            mutableBuilder.addInstructions(
                gate.insertAt,
                """
                    $invoke
                    move-result $reg
                """.trimIndent(),
            )
        }
    }

    val mutableReduced = reducedListMethod.mutableCopy(this)
    for (idx in reducedReturns.asReversed()) {
        val reg = (reducedCode[idx] as OneRegisterInstruction).registerA
        val scratch = if (reg == 0) 1 else 0
        mutableReduced.replaceInstruction(idx, "sget-object v$scratch, $DOWNLOAD_OPTION")
        mutableReduced.addInstructions(
            idx + 1,
            """
                invoke-static { v$reg, v$scratch }, $ADD_TO_REDUCED
                return-object v$reg
            """.trimIndent(),
        )
    }

    mutableHandler.addInstructionsWithLabels(
        0,
        """
            move-object/from16 v0, p1
            sget-object v1, $DOWNLOAD_OPTION
            if-ne v0, v1, :stock_menu
            move-object/from16 v0, p0
            $mediaReadSmali
            iget-object v2, v0, $helperClass->${activityField.name}:$FRAGMENT_ACTIVITY
            move-object/from16 v0, p1
            invoke-static { v0, v1, v2 }, $SAVE_REEL
            move-result v0
            if-eqz v0, :stock_menu
            return-void
        """.trimIndent(),
        ExternalLabel("stock_menu", mutableHandler.getInstruction(0)),
    )

    wireCoreMediaBridges(PATCH_NAME)
    wireImageBridges(PATCH_NAME)
    wireCarouselBridge(PATCH_NAME)
}

@Suppress("unused")
val downloadReelPatch = patch(
    name = PATCH_NAME,
    description = "Adds Download to every reel's menu and saves the video without Instagram's watermark.",
    default = true,
) {
    dependsOn(instagramExtensionPatch, playerQueriesPatch)
    compatibleWith(*AppCompatibilities.instagram())

    executeBytecode {
        requireInstagramStatus("downloadReel")
        applyReelDownloadHooks()
        enableInstagramStatus("downloadReel")
    }
}
