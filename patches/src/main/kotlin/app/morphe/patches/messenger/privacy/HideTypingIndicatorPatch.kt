/*
 * Adapted from SysAdminDoc/HushMessenger (GPL-3.0).
 * https://github.com/SysAdminDoc/HushMessenger
 */
package app.morphe.patches.messenger.privacy

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.morphe.patches.messenger.misc.extension.messengerExtensionPatch
import app.morphe.patches.messenger.misc.settings.messengerSettingsPatch
import app.morphe.patches.messenger.shared.SETTINGS_CLASS
import app.morphe.patches.messenger.shared.STRING
import app.morphe.patches.messenger.shared.canInjectSwitch
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.injectSwitch
import app.morphe.patches.messenger.shared.localRegisterCount
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.originalClassName
import app.morphe.patches.messenger.shared.stringLiterals
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags

private const val TYPING_RUNNABLE_NAME = "ConversationTypingContext\$sendActiveStateRunnable\$1"
private const val TYPING_MAILBOX_CALL = "setTypingIndicatorForThreadWithThreadIdentifier"

val hideTypingIndicatorPatch = patch(
    name = "Hide typing indicator",
    description = "Hides your typing status in both standard and end-to-end encrypted Messenger chats.",
    default = true,
) {
    dependsOn(messengerExtensionPatch, messengerSettingsPatch)
    compatibleWith(*AppCompatibilities.messenger())

    executeBytecode {
        val classes = messengerClasses()
        var hookedCount = 0

        for (cls in classes) {
            for (method in cls.methods) {
                val isStandardTyping = method.name == "run"
                    && method.returnType == "V"
                    && method.parameterTypes.isEmpty()
                    && (cls.type.endsWith("/$TYPING_RUNNABLE_NAME;")
                        || method.originalClassName()?.contains(TYPING_RUNNABLE_NAME) == true
                        || method.stringLiterals().any { it.contains(TYPING_RUNNABLE_NAME) })

                val isEncryptedTyping = !AccessFlags.STATIC.isSet(method.accessFlags)
                    && method.parameterTypes.map { it.toString() } == listOf(STRING, "Z")
                    && TYPING_MAILBOX_CALL in method.stringLiterals()

                if (isStandardTyping) {
                    val mutable = mutableClassDefBy(cls.type).methods.first {
                        it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                    }
                    if (mutable.canInjectSwitch()) {
                        mutable.injectSwitch("$SETTINGS_CLASS->hideTyping()Z")
                        hookedCount++
                    } else {
                        messengerLog.warning("Skipped standard typing indicator hook on ${cls.type}->${method.name}: insufficient scratch registers")
                    }
                } else if (isEncryptedTyping) {
                    val mutable = mutableClassDefBy(cls.type).methods.first {
                        it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                    }
                    val regCount = mutable.implementation?.registerCount ?: continue
                    val typingReg = regCount - 1
                    if (typingReg in 0..15 && mutable.localRegisterCount() >= 0) {
                        mutable.addInstructions(
                            0,
                            """
                            invoke-static {v$typingReg}, $SETTINGS_CLASS->outgoingTyping(Z)Z
                            move-result v$typingReg
                            """.trimIndent(),
                        )
                        hookedCount++
                    } else {
                        messengerLog.warning("Encrypted typing flag register v$typingReg out of range on ${cls.type}->${method.name}")
                    }
                }
            }
        }

        if (hookedCount > 0) {
            enableMessengerStatus("hideTypingIndicator")
        } else {
            messengerLog.warning("No Messenger typing indicator hooks matched this APK build.")
        }
    }
}
