/*
 * Adapted from SysAdminDoc/HushMessenger (GPL-3.0).
 * https://github.com/SysAdminDoc/HushMessenger
 */
package app.morphe.patches.messenger.privacy

import app.morphe.patcher.patch.patch
import app.morphe.patches.messenger.misc.extension.messengerExtensionPatch
import app.morphe.patches.messenger.misc.settings.messengerSettingsPatch
import app.morphe.patches.messenger.shared.HOOKS_CLASS
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.injectPluginGate
import app.morphe.patches.messenger.shared.isPluginGate
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.redexStringTables
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode

private val META_AI_BUTTON_ANCHORS = setOf(
    // Meta AI button shown in the Chats tab toolbar, beside the search box.
    "com.facebook.messaging.inbox.tab.plugins.core.tabtoolbarbutton.aihomebutton.AiHomeButtonKillSwitch",
)

val hideMetaAiButtonPatch = patch(
    name = "Hide Meta AI button",
    description = "Removes the Meta AI button beside the search box at the top of Chats in Messenger. The search box and your chats with Meta AI still work.",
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
                if (!method.isPluginGate(META_AI_BUTTON_ANCHORS, stringTables)) continue
                val mutable = mutableClassDefBy(cls.type).methods.first {
                    it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                }
                if (mutable.injectPluginGate("$HOOKS_CLASS->hideMetaAiButton()Z")) {
                    hookedCount++
                }
            }
        }

        if (hookedCount > 0) {
            enableMessengerStatus("hideMetaAiButton")
        } else {
            messengerLog.warning("No Messenger Meta AI button hooks matched this APK build.")
        }
    }
}
