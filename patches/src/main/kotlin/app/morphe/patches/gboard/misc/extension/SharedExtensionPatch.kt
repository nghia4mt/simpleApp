package app.morphe.patches.gboard.misc.extension

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.util.addInstructions
import com.android.tools.smali.dexlib2.Opcode

private const val SETTINGS_ACTIVITY_CLASS =
    "Lcom/google/android/apps/inputmethod/latin/preference/SettingsActivity;"

private const val SETTINGS_UI_CLASS =
    "Lapp/morphe/extension/gboard/settings/GboardSettingsUi;"

internal object SettingsActivityOnCreateFingerprint : Fingerprint(
    definingClass = SETTINGS_ACTIVITY_CLASS,
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

val sharedExtensionPatch = bytecodePatch {
    extendWith("extensions/gboard.mpe")

    execute {
        val onCreate = SettingsActivityOnCreateFingerprint.method
        val retIdx = onCreate.implementation?.instructions
            ?.indexOfLast { it.opcode == Opcode.RETURN_VOID }
            ?: -1
        if (retIdx >= 0) {
            onCreate.addInstructions(
                retIdx,
                "invoke-static/range { p0 .. p0 }, $SETTINGS_UI_CLASS->attachToSettingsActivity(Landroid/content/Context;)V",
            )
        }
    }
}
