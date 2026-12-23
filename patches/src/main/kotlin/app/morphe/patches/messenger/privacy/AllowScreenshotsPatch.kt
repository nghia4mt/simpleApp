/*
 * Adapted from SysAdminDoc/HushMessenger (GPL-3.0).
 * https://github.com/SysAdminDoc/HushMessenger
 */
package app.morphe.patches.messenger.privacy

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.messenger.misc.extension.messengerExtensionPatch
import app.morphe.patches.messenger.misc.settings.messengerSettingsPatch
import app.morphe.patches.messenger.shared.HOOKS_CLASS
import app.morphe.patches.messenger.shared.args
import app.morphe.patches.messenger.shared.code
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.hookId
import app.morphe.patches.messenger.shared.jumpTargets
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.ref
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val WINDOW = "Landroid/view/Window;"
private const val LAYOUT_PARAMS = "Landroid/view/WindowManager\$LayoutParams;"
private const val SURFACE_VIEW = "Landroid/view/SurfaceView;"

/** Only Messenger's own classes can host the hooked call sites. */
private val MESSENGER_CLASS_PREFIXES = listOf("Lcom/facebook/", "LX/")

private fun String.isMessengerClass(): Boolean = MESSENGER_CLASS_PREFIXES.any { startsWith(it) }

/**
 * Framework calls Messenger uses to block screenshots and screen recording
 * (secret chats, disappearing messages, view-once media).
 *
 * Each call site gets its argument run through an extension hook that strips
 * {@code WindowManager.LayoutParams.FLAG_SECURE} while the setting is on and
 * returns the stock value otherwise.
 */
private enum class ScreenshotHook(val reference: String, val returnsValue: Boolean) {
    /** Clears FLAG_SECURE from a Window flags/mask argument. */
    FLAGS("$HOOKS_CLASS->withoutSecureFlag(I)I", true),

    /** Clears FLAG_SECURE from the flags field of Window attributes before they are applied. */
    ATTRIBUTES("$HOOKS_CLASS->clearSecureLayoutParams($LAYOUT_PARAMS)V", false),

    /** Disables SurfaceView.setSecure(true) so the surface is captured. */
    SURFACE("$HOOKS_CLASS->secureSurface(Z)Z", true),
}

private data class ScreenshotCall(val hook: ScreenshotHook, val registers: List<Int>)

/**
 * Returns the FLAG_SECURE related call this instruction performs, if any.
 * The receiver register is dropped, only the flag/boolean arguments are hooked.
 */
private fun Instruction.screenshotCall(): ScreenshotCall? {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return null
    val reference = ref() as? MethodReference ?: return null
    val parameters = reference.parameterTypes.map { it.toString() }
    val arguments = args().drop(1)
    if (arguments.size != parameters.size) return null

    return when {
        reference.definingClass == WINDOW && reference.name == "addFlags"
            && parameters == listOf("I") -> ScreenshotCall(ScreenshotHook.FLAGS, arguments)

        reference.definingClass == WINDOW && reference.name == "setFlags"
            && parameters == listOf("I", "I") -> ScreenshotCall(ScreenshotHook.FLAGS, arguments)

        reference.definingClass == WINDOW && reference.name == "setAttributes"
            && parameters == listOf(LAYOUT_PARAMS) -> ScreenshotCall(ScreenshotHook.ATTRIBUTES, arguments)

        reference.definingClass == SURFACE_VIEW && reference.name == "setSecure"
            && parameters == listOf("Z") -> ScreenshotCall(ScreenshotHook.SURFACE, arguments)

        else -> null
    }
}

/** Smali that pipes [register] through [hook], writing the result back to the same register. */
private fun MutableMethod.hookSmali(hook: ScreenshotHook, register: Int): String {
    val invoke = if (register > 15) {
        "invoke-static/range {v$register .. v$register}, ${hook.reference}"
    } else {
        "invoke-static {v$register}, ${hook.reference}"
    }
    return if (hook.returnsValue) "$invoke\nmove-result v$register" else invoke
}

val allowScreenshotsPatch = patch(
    name = "Allow screenshots",
    description = "Removes FLAG_SECURE window protection so screenshots and screen recording work in " +
        "secret chats, disappearing messages, and view-once media.",
    default = true,
) {
    dependsOn(messengerExtensionPatch, messengerSettingsPatch)
    compatibleWith(*AppCompatibilities.messenger())

    executeBytecode {
        var hookedCount = 0

        for (cls in messengerClasses()) {
            if (!cls.type.isMessengerClass()) continue

            for (method in cls.methods) {
                if (method.implementation == null) continue
                val targets = method.jumpTargets()
                val sites = method.code().withIndex().mapNotNull { (index, insn) ->
                    val call = insn.screenshotCall() ?: return@mapNotNull null
                    if (index in targets) {
                        messengerLog.warning("Skipped screenshot hook at branch target of ${method.hookId()}")
                        null
                    } else {
                        index to call
                    }
                }
                if (sites.isEmpty()) continue

                val mutable = mutableClassDefByOrNull(cls.type)?.methods?.firstOrNull {
                    it.name == method.name
                        && it.parameterTypes == method.parameterTypes
                        && it.returnType == method.returnType
                } ?: continue

                // Highest index first so earlier insertion points stay valid.
                for ((index, call) in sites.sortedByDescending { it.first }) {
                    try {
                        mutable.addInstructions(
                            index,
                            call.registers.joinToString("\n") { mutable.hookSmali(call.hook, it) },
                        )
                        hookedCount++
                    } catch (e: PatchException) {
                        messengerLog.warning("Skipped screenshot hook on ${method.hookId()}[$index]: ${e.message}")
                    }
                }
            }
        }

        if (hookedCount > 0) {
            enableMessengerStatus("allowScreenshots")
        } else {
            messengerLog.warning("No Messenger screenshot protection hooks matched this APK build.")
        }
    }
}
