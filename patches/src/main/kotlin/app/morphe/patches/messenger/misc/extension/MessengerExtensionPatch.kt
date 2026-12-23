package app.morphe.patches.messenger.misc.extension

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import app.morphe.patches.messenger.shared.SETTINGS_CLASS
import app.morphe.patches.shared.misc.extension.sharedExtensionPatch
import app.morphe.util.executeBytecode
import app.morphe.util.superclassChain
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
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
            val instructions = declaring.implementation?.instructions?.toList().orEmpty()
            val superOnCreateIdx = instructions.indexOfFirst { insn ->
                if (insn.opcode != Opcode.INVOKE_SUPER && insn.opcode != Opcode.INVOKE_SUPER_RANGE) {
                    return@indexOfFirst false
                }
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@indexOfFirst false
                ref.name == "onCreate" && ref.parameterTypes.isEmpty() && ref.returnType == "V"
            }
            val insertIndex = if (superOnCreateIdx >= 0) superOnCreateIdx + 1 else 0
            declaring.addInstruction(
                insertIndex,
                "invoke-static/range { p0 .. p0 }, $SETTINGS_CLASS->initContext(Landroid/content/Context;)V",
            )
        }
    }
}
