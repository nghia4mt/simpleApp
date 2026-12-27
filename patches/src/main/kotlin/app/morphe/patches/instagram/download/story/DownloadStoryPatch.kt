package app.morphe.patches.instagram.download.story

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.download.replaceMediaStub
import app.morphe.patches.instagram.download.resolvedModels
import app.morphe.patches.instagram.download.wireCoreMediaBridges
import app.morphe.patches.instagram.download.wireImageBridges
import app.morphe.patches.instagram.download.wireStoryMusicBridges
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_EXTENSION_PACKAGE
import app.morphe.patches.instagram.shared.enableInstagramStatus
import app.morphe.patches.instagram.shared.fieldRef
import app.morphe.patches.instagram.shared.freeLocalsAt
import app.morphe.patches.instagram.shared.invokeRegisters
import app.morphe.patches.instagram.shared.localRegisterCount
import app.morphe.patches.instagram.shared.methodRef
import app.morphe.patches.instagram.shared.mutableCopy
import app.morphe.patches.instagram.shared.originalClassName
import app.morphe.patches.instagram.shared.parameterRegister
import app.morphe.patches.instagram.shared.parameterRegisterNumber
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.requireInstagramStatus
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.classDefForEachReferencing
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val PATCH_NAME = "Download any story"
private const val STORY_DOWNLOAD_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/download/StoryDownload;"
private const val BUILDING_HOOK = "$STORY_DOWNLOAD_CLASS->building(Ljava/lang/Object;)V"
private const val LABELS_HOOK = "$STORY_DOWNLOAD_CLASS->labels([Ljava/lang/CharSequence;)[Ljava/lang/CharSequence;"
private const val LABEL_LIST_HOOK = "$STORY_DOWNLOAD_CLASS->labelList(Ljava/util/List;)V"
private const val SAVE_STORY_HOOK = "$STORY_DOWNLOAD_CLASS->save(Ljava/lang/CharSequence;Ljava/lang/Object;)Z"
private const val MENU_CLOSED_HOOK = "$STORY_DOWNLOAD_CLASS->menuClosed(Ljava/lang/Object;)V"

private const val HELPER_NAME = "ReelOptionsOverflowHelper"
private const val REEL_ITEM = "Lcom/instagram/model/reels/ReelItem;"
private const val LABEL = "Ljava/lang/CharSequence;"
private const val LABEL_ARRAY = "[Ljava/lang/CharSequence;"
private const val LABEL_LIST_TYPE = "Ljava/util/ArrayList;"
private const val DISMISS_LISTENER = "Landroid/content/DialogInterface\$OnDismissListener;"
private const val CLICK_LISTENER = "Landroid/content/DialogInterface\$OnClickListener;"
private val CLICK_PARAMS = listOf("Landroid/content/DialogInterface;", "I")

private data class ListenerLookup(
    val method: Method,
    val at: Int,
    val labelReg: Int,
    val menuReg: Int,
    val spareReg: Int,
)

private fun Method.findLabelLookups(
    helperType: String,
    builders: List<Method>,
): List<ListenerLookup> {
    val code = readOnlyInstructions()
    val builderSet = builders.map { "${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }.toSet()
    val results = mutableListOf<ListenerLookup>()
    for (idx in code.indices) {
        val op = code[idx].opcode
        if (op != Opcode.INVOKE_STATIC && op != Opcode.INVOKE_STATIC_RANGE) continue
        val call = code[idx].methodRef() ?: continue
        val sig = "${call.name}(${call.parameterTypes.joinToString("")})${call.returnType}"
        if (call.definingClass != helperType || sig !in builderSet) continue
        val move = code.getOrNull(idx + 1) ?: continue
        if (move.opcode != Opcode.MOVE_RESULT_OBJECT) continue
        val arrayReg = (move as OneRegisterInstruction).registerA
        val helperIdx = call.parameterTypes.indexOfFirst { it.toString() == helperType }
        val menuReg = code[idx].invokeRegisters().getOrNull(helperIdx) ?: continue
        val agetIdx = (idx + 2 until minOf(idx + 12, code.size)).firstOrNull {
            code[it].opcode == Opcode.AGET_OBJECT && (code[it] as TwoRegisterInstruction).registerB == arrayReg
        } ?: continue
        val labelReg = (code[agetIdx] as TwoRegisterInstruction).registerA
        if (labelReg > 15 || menuReg > 15) continue
        val spare = freeLocalsAt(PATCH_NAME, agetIdx + 1, 1, except = listOf(labelReg, menuReg)).firstOrNull()
            ?: continue
        results += ListenerLookup(this, agetIdx, labelReg, menuReg, spare)
    }
    return results
}

private fun BytecodePatchContext.applyStoryDownloadHooks() {
    val mediaType = resolvedModels().media
    val helpers = mutableListOf<ClassDef>()
    val clickListeners = mutableListOf<Method>()

    classDefForEachReferencing(types = listOf(REEL_ITEM)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        if (cls.originalClassName() == HELPER_NAME) helpers += cls
    }
    val helper = helpers.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one $HELPER_NAME class, found ${helpers.size}")
    val helperType = helper.type

    classDefForEachReferencing(types = listOf(helperType)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        if (CLICK_LISTENER in cls.interfaces) {
            cls.methods.filterTo(clickListeners) { m ->
                m.name == "onClick" &&
                    m.returnType == "V" &&
                    m.parameterTypes.map(CharSequence::toString) == CLICK_PARAMS &&
                    m.readOnlyInstructions().any { insn ->
                        (insn.opcode == Opcode.INVOKE_STATIC || insn.opcode == Opcode.INVOKE_STATIC_RANGE) &&
                            insn.methodRef()?.returnType == LABEL_ARRAY
                    }
            }
        }
    }

    val statics = helper.methods.filter { AccessFlags.STATIC.isSet(it.accessFlags) && it.implementation != null }
    val arrayBuilders = statics.filter {
        it.returnType == LABEL_ARRAY && helperType in it.parameterTypes.map(CharSequence::toString)
    }
    val listBuilders = statics.filter {
        it.returnType == LABEL_LIST_TYPE && helperType in it.parameterTypes.map(CharSequence::toString)
    }
    if (arrayBuilders.isEmpty()) {
        throw PatchException("$PATCH_NAME: $helperType has no static label array builders")
    }
    val handlers = statics.filter { m ->
        val params = m.parameterTypes.map(CharSequence::toString)
        m.returnType == "V" && params.lastOrNull() == LABEL && helperType in params
    }
    if (handlers.isEmpty()) {
        throw PatchException("$PATCH_NAME: $helperType has no tapped label handlers")
    }

    val allBuilders = arrayBuilders + listBuilders
    val builderReturns = allBuilders.associateWith { builder ->
        val code = builder.readOnlyInstructions()
        val rets = code.indices.filter { code[it].opcode == Opcode.RETURN_OBJECT }
        if (rets.isEmpty()) {
            throw PatchException("$PATCH_NAME: $helperType->${builder.name} has no return-object")
        }
        rets
    }

    val storyField = helper.fields.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == REEL_ITEM
    } ?: throw PatchException("$PATCH_NAME: expected one $REEL_ITEM field on $helperType")

    val reelMediaFields = arrayBuilders.flatMap { builder ->
        builder.readOnlyInstructions().mapNotNull { insn ->
            if (insn.opcode != Opcode.IGET_OBJECT) return@mapNotNull null
            val ref = insn.fieldRef() ?: return@mapNotNull null
            if (ref.definingClass == REEL_ITEM && ref.type == mediaType) ref.toString() else null
        }
    }.distinct()
    val mediaField = reelMediaFields.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one $mediaType field on $REEL_ITEM, found $reelMediaFields")

    val mutableHandlers = handlers.map { it.mutableCopy(this) }
    mutableHandlers.forEach {
        if (it.localRegisterCount() < 2) {
            throw PatchException("$PATCH_NAME: handler ${it.name} needs at least 2 local registers")
        }
    }
    val lookups = clickListeners.flatMap { it.findLabelLookups(helperType, arrayBuilders) }

    // Wire media & story bridges first
    replaceMediaStub(
        PATCH_NAME,
        "storyMedia",
        listOf("Ljava/lang/Object;"),
        "Ljava/lang/Object;",
        2,
        """
            if-eqz p0, :none
            check-cast p0, $helperType
            iget-object p0, p0, $helperType->${storyField.name}:$REEL_ITEM
            if-eqz p0, :none
            iget-object p0, p0, $mediaField
            :none
            return-object p0
        """,
        this,
    )
    wireCoreMediaBridges(PATCH_NAME)
    wireImageBridges(PATCH_NAME)
    wireStoryMusicBridges(PATCH_NAME)

    // Hook label builders
    for ((builder, returns) in builderReturns) {
        val mutable = builder.mutableCopy(this)
        val isList = builder.returnType == LABEL_LIST_TYPE
        val hook = if (isList) LABEL_LIST_HOOK else LABELS_HOOK
        val menuReg = builder.parameterRegisterNumber(
            builder.parameterTypes.indexOfFirst { it.toString() == helperType },
        )
        for (retIdx in returns.asReversed()) {
            val reg = (mutable.getInstruction(retIdx) as OneRegisterInstruction).registerA
            val call = if (reg > 15) {
                "invoke-static/range { v$reg .. v$reg }, $hook"
            } else {
                "invoke-static { v$reg }, $hook"
            }
            mutable.replaceInstruction(retIdx, call)
            mutable.addInstructions(
                retIdx + 1,
                if (isList) {
                    "return-object v$reg"
                } else {
                    "move-result-object v$reg\nreturn-object v$reg"
                },
            )
        }
        val buildingCall = if (menuReg > 15) {
            "invoke-static/range { v$menuReg .. v$menuReg }, $BUILDING_HOOK"
        } else {
            "invoke-static { v$menuReg }, $BUILDING_HOOK"
        }
        mutable.addInstructions(0, buildingCall)
    }

    // Hook option tap handlers
    for (handler in mutableHandlers) {
        val params = handler.parameterTypes.map(CharSequence::toString)
        val labelParam = handler.parameterRegister(params.lastIndex)
        val menuParam = handler.parameterRegister(params.indexOf(helperType))
        val dismissIdx = params.indexOf(DISMISS_LISTENER)
        val dismissSmali = if (dismissIdx < 0) {
            ""
        } else {
            "move-object/from16 v0, ${handler.parameterRegister(dismissIdx)}\ninvoke-static { v0 }, $MENU_CLOSED_HOOK"
        }
        handler.addInstructionsWithLabels(
            0,
            """
                move-object/from16 v0, $labelParam
                move-object/from16 v1, $menuParam
                invoke-static { v0, v1 }, $SAVE_STORY_HOOK
                move-result v0
                if-eqz v0, :stock_handler
                $dismissSmali
                return-void
            """.trimIndent(),
            ExternalLabel("stock_handler", handler.getInstruction(0)),
        )
    }

    // Hook click listener label lookups (if any)
    for ((listener, sites) in lookups.groupBy { it.method }) {
        val mutable = listener.mutableCopy(this)
        for (site in sites.sortedByDescending { it.at }) {
            mutable.addInstructionsWithLabels(
                site.at + 1,
                """
                    invoke-static { v${site.labelReg}, v${site.menuReg} }, $SAVE_STORY_HOOK
                    move-result v${site.spareReg}
                    if-eqz v${site.spareReg}, :stock_click
                    return-void
                """.trimIndent(),
                ExternalLabel("stock_click", mutable.getInstruction(site.at + 1)),
            )
        }
    }
}

@Suppress("unused")
val downloadStoryPatch = patch(
    name = PATCH_NAME,
    description = "Adds Download to every story and highlight menu to save videos and photos directly.",
    default = true,
) {
    dependsOn(instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    executeBytecode {
        requireInstagramStatus("downloadStory")
        applyStoryDownloadHooks()
        enableInstagramStatus("downloadStory")
    }
}
