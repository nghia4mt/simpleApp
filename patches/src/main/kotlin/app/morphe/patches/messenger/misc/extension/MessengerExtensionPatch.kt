package app.morphe.patches.messenger.misc.extension

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import app.morphe.patches.shared.misc.extension.EXTENSION_CLASS_DESCRIPTOR
import app.morphe.patches.shared.misc.extension.sharedExtensionPatch
import app.morphe.util.executeBytecode
import app.morphe.util.superclassChain
import org.w3c.dom.Element

private const val DEFAULT_APPLICATION = "com.facebook.orca.app.OrcaApplication"

/**
 * Merges the shared and Messenger extensions and passes the Application context
 * on startup while keeping Messenger's default package name (com.facebook.orca).
 */
val messengerExtensionPatch = patch {
    dependsOn(sharedExtensionPatch(extensionName = "messenger", isYouTubeOrYouTubeMusic = false))

    execute {
        val appClassName = document("AndroidManifest.xml").use { doc ->
            val appNode = doc.getElementsByTagName("application").item(0) as? Element
            val raw = appNode?.getAttribute("android:name").orEmpty().trim()
            if (raw.isEmpty()) {
                DEFAULT_APPLICATION
            } else if (raw.startsWith(".")) {
                val pkg = doc.documentElement.getAttribute("package").trim()
                "$pkg$raw"
            } else {
                raw
            }
        }
        val appDescriptor = "L${appClassName.replace('.', '/')};"
        executeBytecode {
            val declaring = superclassChain(appDescriptor)
                .mapNotNull { type -> mutableClassDefByOrNull(type) }
                .firstNotNullOfOrNull { classDef ->
                    classDef.methods.singleOrNull { method ->
                        method.name == "onCreate"
                            && method.parameterTypes.isEmpty()
                            && method.returnType == "V"
                            && method.implementation != null
                    }
                } ?: throw PatchException(
                "Neither $appDescriptor nor a superclass in the APK declares onCreate()",
            )
            declaring.addInstruction(
                0,
                "invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS_DESCRIPTOR->setContext(Landroid/content/Context;)V",
            )
        }
    }
}
