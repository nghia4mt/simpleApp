package app.morphe.patches.gboard.misc.extension

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.shared.misc.extension.ExtensionHook
import app.morphe.patches.shared.misc.extension.sharedExtensionPatch as extendShared

private const val SETTINGS_ACTIVITY_CLASS =
    "Lcom/google/android/apps/inputmethod/latin/preference/SettingsActivity;"

private val GBOARD_ONLY = setOf(AppCompatibilities.GBOARD_PACKAGE)

internal object SettingsActivityOnCreateFingerprint : Fingerprint(
    definingClass = SETTINGS_ACTIVITY_CLASS,
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

private val settingsInitHook = ExtensionHook(
    fingerprint = SettingsActivityOnCreateFingerprint,
    postContextClassDescriptor = "Lapp/morphe/extension/gboard/settings/GboardSettingsUi;",
    postContextMethodName = "attachToSettingsActivity",
    packageNames = GBOARD_ONLY,
)

private val gboardExtensionPatch = extendShared(
    extensionName = "gboard",
    isYouTubeOrYouTubeMusic = false,
    settingsInitHook,
)

val sharedExtensionPatch = bytecodePatch {
    dependsOn(gboardExtensionPatch)
}
