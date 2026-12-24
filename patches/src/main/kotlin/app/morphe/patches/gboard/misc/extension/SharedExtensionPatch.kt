package app.morphe.patches.gboard.misc.extension

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.gboard.misc.signature.signatureBypassPatch
import app.morphe.util.addInstructions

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

internal val sharedExtensionPatch = bytecodePatch {
    dependsOn(signatureBypassPatch)
    extendWith("extensions/gboard.mpe")

    execute {
        // Insert at index 0 where p0 is guaranteed to hold `this` (R8 may reuse p0 before return-void).
        SettingsActivityOnCreateFingerprint.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p0 }, $SETTINGS_UI_CLASS->attachToSettingsActivity(Landroid/content/Context;)V",
        )
    }
}
