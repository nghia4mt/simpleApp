/*
 * Adapted from SysAdminDoc/HushMessenger (GPL-3.0).
 * https://github.com/SysAdminDoc/HushMessenger
 */
package app.morphe.patches.messenger.ads

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.messenger.misc.extension.messengerExtensionPatch
import app.morphe.patches.messenger.misc.settings.messengerSettingsPatch
import app.morphe.patches.messenger.shared.FB_USER_SESSION
import app.morphe.patches.messenger.shared.SETTINGS_CLASS
import app.morphe.patches.messenger.shared.STRING
import app.morphe.patches.messenger.shared.branchTarget
import app.morphe.patches.messenger.shared.canInjectSwitch
import app.morphe.patches.messenger.shared.code
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.injectPluginGate
import app.morphe.patches.messenger.shared.injectSwitch
import app.morphe.patches.messenger.shared.isPluginGate
import app.morphe.patches.messenger.shared.jumpTargets
import app.morphe.patches.messenger.shared.localRegisterCount
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.redexStringTables
import app.morphe.patches.messenger.shared.ref
import app.morphe.patches.messenger.shared.stringLiterals
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private val AD_PLUGIN_ANCHORS = setOf(
    // Ad context banner shown inside business chats.
    "com.facebook.messaging.nativepagereply.plugins.adscontextprovider.threadviewbanner.CTMAdsThreadViewBannerImplementation",
    // Promotions inside chat threads (standard & E2EE/msys).
    "com.facebook.messaging.quickpromotion.plugins.threadview.QuickpromotionThreadviewKillSwitch",
    "com.facebook.messaging.quickpromotion.plugins.threadviewmsys.QuickpromotionThreadviewmsysKillSwitch",
    // Promotions inside the inbox/chat list (standard & E2EE/msys).
    "com.facebook.messaging.quickpromotion.plugins.threadlist.QuickpromotionThreadlistKillSwitch",
    "com.facebook.messaging.quickpromotion.plugins.threadlistmsys.QuickpromotionThreadlistmsysKillSwitch",
)

private const val INBOX_IMPRESSION_TRACKER = "InboxCustomizedImpressionTracker"
private const val INBOX_VISIBILITY_EVENT = "inbox2_vr"
private const val REQ_CONTEXT_CLOSE = "Lcom/facebook/fury/context/ReqContext;->close()V"
private const val AD_ENTRY_ID = "ad_id"
private const val AD_ENTRY_PAGE = "page_id"
private const val AD_ENTRY_TOKEN = "ad_impression_client_token"

private fun Method.isAdEntryEvent(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "V") return false
    val params = parameterTypes.map { it.toString() }
    if (params.size != 6 || params[1] != FB_USER_SESSION || params.drop(2) != List(4) { STRING }) return false
    val literals = stringLiterals()
    return AD_ENTRY_ID in literals && (AD_ENTRY_PAGE in literals || AD_ENTRY_TOKEN in literals)
}

private fun Method.isInboxVisibilityEvent(): Boolean {
    if (AccessFlags.STATIC.isSet(accessFlags)
        || returnType != "V"
        || parameterTypes.size != 2
        || parameterTypes[1].toString() != "Z"
    ) return false
    val literals = stringLiterals()
    return INBOX_VISIBILITY_EVENT in literals && INBOX_IMPRESSION_TRACKER in literals
}

private val FIELD_WRITE = Regex("^[isa]put")

private fun List<Instruction>.castsAfterNullCheck(at: Int): Boolean {
    val check = this[at] as? FiveRegisterInstruction ?: return false
    val target = (check as ReferenceInstruction).reference as? MethodReference ?: return false
    val answer = getOrNull(at - 1) as? OneRegisterInstruction ?: return false
    val cast = getOrNull(at + 1) as? OneRegisterInstruction ?: return false
    return check.opcode == Opcode.INVOKE_STATIC
        && target.returnType == "V"
        && target.parameterTypes.map { it.toString() } == listOf("Ljava/lang/Object;")
        && check.registerCount == 1
        && answer.opcode == Opcode.MOVE_RESULT_OBJECT
        && answer.registerA == check.registerC
        && cast.opcode == Opcode.CHECK_CAST
        && cast.registerA == check.registerC
}

private fun List<Instruction>.rethrowsAt(at: Int?): Boolean {
    val caught = at?.let(::getOrNull) as? OneRegisterInstruction ?: return false
    val rethrow = getOrNull(at + 1) as? OneRegisterInstruction ?: return false
    return caught.opcode == Opcode.MOVE_EXCEPTION
        && rethrow.opcode == Opcode.THROW
        && rethrow.registerA == caught.registerA
}

private fun MutableMethod.injectInboxVisibilitySkip(): Boolean {
    val impl = implementation ?: return false
    val instructions = impl.instructions.toList()
    val nameIdx = instructions.indices.singleOrNull {
        (instructions[it].ref() as? StringReference)?.string == INBOX_VISIBILITY_EVENT
    } ?: return false
    val nameReg = (instructions[nameIdx] as? OneRegisterInstruction)?.registerA ?: return false
    val create = instructions.getOrNull(nameIdx + 1)?.takeIf { it.opcode == Opcode.NEW_INSTANCE } ?: return false
    val eventReg = (create as OneRegisterInstruction).registerA
    if (eventReg !in 0..15 || eventReg == nameReg || eventReg >= localRegisterCount()) return false
    val eventType = (create.ref() as? TypeReference)?.type ?: return false
    val init = instructions.getOrNull(nameIdx + 2) as? FiveRegisterInstruction ?: return false
    if (init.opcode != Opcode.INVOKE_DIRECT
        || init.ref().toString() != "$eventType-><init>($STRING)V"
        || init.registerCount != 2
        || init.registerC != eventReg
        || init.registerD != nameReg
    ) return false
    val submit = (nameIdx + 3 until instructions.size).firstOrNull { i ->
        val call = instructions[i] as? FiveRegisterInstruction ?: return@firstOrNull false
        val target = (call as ReferenceInstruction).reference as? MethodReference ?: return@firstOrNull false
        call.opcode == Opcode.INVOKE_VIRTUAL
            && target.returnType == "V"
            && target.parameterTypes.map { it.toString() } == listOf(eventType)
            && call.registerCount == 2
            && call.registerD == eventReg
    } ?: return false
    val skipped = nameIdx + 1..submit
    val targets = jumpTargets()
    if (skipped.any {
            it in targets
                || instructions[it] is OffsetInstruction
                || !instructions[it].opcode.canContinue()
                || instructions[it].opcode == Opcode.MONITOR_ENTER
                || instructions[it].opcode == Opcode.MONITOR_EXIT
        }
    ) return false
    for (i in nameIdx + 1 until submit) {
        val call = (instructions[i] as? ReferenceInstruction)?.reference as? MethodReference
        val receiver = when (val instruction = instructions[i]) {
            is FiveRegisterInstruction -> instruction.registerC.takeIf { instruction.registerCount > 0 }
            is RegisterRangeInstruction -> instruction.startRegister.takeIf { instruction.registerCount > 0 }
            else -> null
        }
        val invoke = instructions[i].opcode.name.startsWith("invoke")
        val answerUsed = instructions.getOrNull(i + 1)?.opcode?.name?.startsWith("move-result") == true
        if (FIELD_WRITE.containsMatchIn(instructions[i].opcode.name)
            || (invoke && call == null)
            || (call != null && receiver != eventReg && (call.returnType == "V" || !answerUsed) && !instructions.castsAfterNullCheck(i))
        ) return false
    }
    val addresses = instructions.runningFold(0) { address, instruction -> address + instruction.codeUnits }
    val indexAt = instructions.indices.associateBy { addresses[it] }
    val covered = impl.tryBlocks.filter { block ->
        (nameIdx + 1..submit + 2).any {
            it < instructions.size && addresses[it] in block.startCodeAddress until block.startCodeAddress + block.codeUnitCount
        }
    }
    if (covered.any { block -> block.exceptionHandlers.any { !instructions.rethrowsAt(indexAt[it.handlerCodeAddress]) } }) {
        return false
    }
    val written = skipped.flatMap { i ->
        val instruction = instructions[i]
        if (!instruction.opcode.setsRegister()) return@flatMap emptyList()
        val register = (instruction as OneRegisterInstruction).registerA
        if (instruction.opcode.setsWideRegister()) listOf(register, register + 1) else listOf(register)
    }.toSet()
    val guard = instructions.getOrNull(submit + 1) as? OneRegisterInstruction
    val close = instructions.getOrNull(submit + 2) as? FiveRegisterInstruction
    if (guard == null
        || guard.opcode != Opcode.IF_EQZ
        || instructions.branchTarget(submit + 1) != submit + 3
        || close?.opcode != Opcode.INVOKE_INTERFACE
        || (close as ReferenceInstruction).reference.toString() != REQ_CONTEXT_CLOSE
        || close.registerCount != 1
        || close.registerC != guard.registerA
        || guard.registerA in written
        || instructions.getOrNull(submit + 3)?.opcode != Opcode.RETURN_VOID
    ) return false

    addInstructionsWithLabels(
        nameIdx + 1,
        """
        invoke-static {}, $SETTINGS_CLASS->stopAdEvents()Z
        move-result v$eventReg
        if-nez v$eventReg, :skip_ad_event
        """.trimIndent(),
        ExternalLabel("skip_ad_event", getInstruction(submit + 1)),
    )
    return true
}

val hideChatAdsPatch = patch(
    name = "Hide ads in chats",
    description = "Hides ad banners, chat promotions, inbox promotions, and ad impression tracking events in Messenger.",
    default = true,
) {
    dependsOn(messengerExtensionPatch, messengerSettingsPatch)
    compatibleWith(*AppCompatibilities.messenger())

    executeBytecode {
        val classes = messengerClasses()
        val stringTables = redexStringTables(classes)
        var hookedCount = 0

        for (cls in classes) {
            for (method in cls.methods) {
                when {
                    method.isPluginGate(AD_PLUGIN_ANCHORS, stringTables) -> {
                        val mutable = mutableClassDefBy(cls.type).methods.first {
                            it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                        }
                        if (mutable.injectPluginGate("$SETTINGS_CLASS->hideChatAds()Z")) {
                            hookedCount++
                        }
                    }

                    method.isAdEntryEvent() -> {
                        val mutable = mutableClassDefBy(cls.type).methods.first {
                            it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                        }
                        if (mutable.canInjectSwitch()) {
                            mutable.injectSwitch("$SETTINGS_CLASS->stopAdEvents()Z", "0x0")
                            hookedCount++
                        } else {
                            messengerLog.warning("Skipped ad entry event hook on ${cls.type}->${method.name}: insufficient scratch registers")
                        }
                    }

                    method.isInboxVisibilityEvent() -> {
                        val mutable = mutableClassDefBy(cls.type).methods.first {
                            it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                        }
                        if (mutable.injectInboxVisibilitySkip()) {
                            hookedCount++
                        } else {
                            messengerLog.warning("Skipped inbox visibility event hook on ${cls.type}->${method.name}")
                        }
                    }
                }
            }
        }

        if (hookedCount > 0) {
            enableMessengerStatus("hideChatAds")
        } else {
            messengerLog.warning("No Messenger chat ad hooks matched this APK build.")
        }
    }
}
