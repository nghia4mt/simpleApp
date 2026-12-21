package app.morphe.patches.facebook.misc.settings

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.facebook.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.facebook.misc.extension.facebookExtensionPatch
import app.morphe.patches.facebook.misc.extension.patchLog
import app.morphe.patches.facebook.misc.resignedtrust.fbnsSignersPatch
import app.morphe.patches.facebook.misc.resignedtrust.ownSignersPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import app.morphe.util.superclassChain

internal const val ENTRY = "$EXTENSION_PACKAGE/settings/SettingsEntry;"

/** The activity the manifest's launcher alias targets. A manifest name is never obfuscated. */
internal const val MAIN_TAB_ACTIVITY = "Lcom/facebook/katana/activity/FbMainTabActivity;"

internal fun BytecodePatchContext.declaredInHierarchy(
    type: String,
    name: String,
    vararg parameters: String,
): MutableMethod = superclassChain(type)
    .mapNotNull { mutableClassDefByOrNull(it) }
    .firstNotNullOfOrNull { classDef ->
        classDef.methods.singleOrNull { method ->
            method.name == name && method.returnType == "V" && method.implementation != null &&
                method.parameterTypes.map { it.toString() } == parameters.toList()
        }
    } ?: throw PatchException("No class of $type's hierarchy declares $name(${parameters.joinToString("")})V")

/**
 * Minimal settings hook for simpleApp Facebook patches.
 * Long-pressing the Facebook logo opens the minimal settings dialog.
 */
internal val settingsPatch = patch {
    dependsOn(facebookExtensionPatch, ownSignersPatch, fbnsSignersPatch)
    compatibleWith(*AppCompatibilities.facebook())

    executeBytecode {
        declaredInHierarchy(MAIN_TAB_ACTIVITY, "onResume").addInstruction(
            0,
            "invoke-static/range { p0 .. p0 }, $ENTRY->onActivityResumed(Landroid/app/Activity;)V",
        )
        try {
            hookLogoLongPress()
        } catch (moved: PatchException) {
            patchLog.warning("${moved.message}. Long-press settings entry skipped.")
        }
    }
}
