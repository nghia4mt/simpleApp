/*
 * Adapted from SysAdminDoc/HushMessenger (GPL-3.0).
 * https://github.com/SysAdminDoc/HushMessenger
 */
package app.morphe.patches.messenger.privacy

import app.morphe.patcher.patch.patch
import app.morphe.patches.messenger.misc.extension.messengerExtensionPatch
import app.morphe.patches.messenger.misc.settings.messengerSettingsPatch
import app.morphe.patches.messenger.shared.HOOKS_CLASS
import app.morphe.patches.messenger.shared.allStrings
import app.morphe.patches.messenger.shared.canInjectSwitch
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.injectSwitch
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.originalClassName
import app.morphe.patches.messenger.shared.redexStringTables
import app.morphe.patches.messenger.shared.stringLiterals
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags

private const val MONTAGE_CARD = "Lcom/facebook/messaging/montage/model/MontageCard;"
private const val STORY_MARK_READ_TAG = "MontageMsysMarkReadHandler"

val viewStoriesAnonymouslyPatch = patch(
    name = "View stories anonymously",
    description = "Skips the outgoing story \"Seen\" report so the people whose stories you open never see you in their viewer list.",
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
                // The story mark-read handler takes the opened MontageCard plus the seen flag and
                // reports it to the server. It is identified by the handler tag Messenger logs it with.
                val isStoryMarkRead = !AccessFlags.STATIC.isSet(method.accessFlags)
                    && method.returnType == "V"
                    && method.parameterTypes.map { it.toString() } == listOf(MONTAGE_CARD, "Z")
                    && (STORY_MARK_READ_TAG in method.allStrings(stringTables)
                        || method.originalClassName()?.contains(STORY_MARK_READ_TAG) == true
                        || method.stringLiterals().any { it.contains(STORY_MARK_READ_TAG) })

                if (!isStoryMarkRead) {
                    continue
                }

                val mutable = mutableClassDefBy(cls.type).methods.first {
                    it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                }
                if (!mutable.canInjectSwitch()) {
                    continue
                }
                mutable.injectSwitch("$HOOKS_CLASS->viewStoriesAnonymously()Z")
                hookedCount++
            }
        }

        if (hookedCount > 0) {
            enableMessengerStatus("viewStoriesAnonymously")
        } else {
            messengerLog.warning("No Messenger story mark-read hooks matched this APK build.")
        }
    }
}
