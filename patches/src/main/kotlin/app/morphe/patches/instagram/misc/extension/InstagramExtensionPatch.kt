package app.morphe.patches.instagram.misc.extension

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.shared.INSTAGRAM_HOOKS_CLASS
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.shared.misc.extension.EXTENSION_CLASS_DESCRIPTOR
import app.morphe.patches.shared.misc.extension.sharedExtensionPatch
import app.morphe.util.executeBytecode
import app.morphe.util.superclassChain
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Document
import org.w3c.dom.Element

private const val DEFAULT_APPLICATION = "com.instagram.app.InstagramAppShell"
private const val SET_CONTEXT_CALL = "$EXTENSION_CLASS_DESCRIPTOR->setContext(Landroid/content/Context;)V"
private const val INIT_CONTEXT_CALL = "$INSTAGRAM_HOOKS_CLASS->initContext(Landroid/content/Context;)V"

internal fun resolveApplicationClassName(manifest: Document): String {
    val appNode = manifest.getElementsByTagName("application").item(0) as? Element
    val raw = appNode?.getAttribute("android:name").orEmpty().trim()
    return when {
        raw.isEmpty() -> DEFAULT_APPLICATION
        raw.startsWith(".") -> "${manifest.documentElement.getAttribute("package").trim()}$raw"
        else -> raw
    }
}

internal fun ensureInstagramMinSdk(manifest: Document) {
    val sdk = manifest.getElementsByTagName("uses-sdk").item(0) as? Element ?: return
    val current = sdk.getAttribute("android:minSdkVersion").toIntOrNull() ?: return
    if (current in 1 until AppCompatibilities.INSTAGRAM_TARGET_MIN_SDK) {
        sdk.setAttribute("android:minSdkVersion", AppCompatibilities.INSTAGRAM_TARGET_MIN_SDK.toString())
    }
}

/**
 * Merges the shared and Instagram extensions and initializes the extension context
 * at the start of Instagram's Application.onCreate().
 */
val instagramExtensionPatch = patch {
    dependsOn(sharedExtensionPatch(extensionName = "instagram", isYouTubeOrYouTubeMusic = false))

    execute {
        val appClassName = document("AndroidManifest.xml").use { doc ->
            ensureInstagramMinSdk(doc)
            resolveApplicationClassName(doc)
        }
        val appDescriptor = "L${appClassName.replace('.', '/')};"

        executeBytecode {
            val declaring = superclassChain(appDescriptor)
                .mapNotNull { type -> mutableClassDefByOrNull(type) }
                .firstNotNullOfOrNull { classDef ->
                    classDef.methods.singleOrNull { method ->
                        method.name == "onCreate" &&
                            method.parameterTypes.isEmpty() &&
                            method.returnType == "V" &&
                            method.implementation != null
                    }
                } ?: throw PatchException(
                "Neither $appDescriptor nor a superclass in the APK declares onCreate()",
            )

            val alreadyPatched = declaring.implementation?.instructions?.any { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                ref?.toString() == SET_CONTEXT_CALL || ref?.toString() == INIT_CONTEXT_CALL
            } == true
            if (alreadyPatched) {
                throw PatchException("This APK is already patched by simpleApp. Patch the original Instagram APK instead.")
            }

            declaring.addInstruction(0, "invoke-static/range { p0 .. p0 }, $INIT_CONTEXT_CALL")
            declaring.addInstruction(0, "invoke-static/range { p0 .. p0 }, $SET_CONTEXT_CALL")
        }
    }
}
