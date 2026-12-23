/*
 * Adapted from SysAdminDoc/HushMessenger (GPL-3.0).
 */
package app.morphe.patches.messenger.misc.settings

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patches.messenger.misc.extension.messengerExtensionPatch
import app.morphe.patches.messenger.misc.resignedtrust.fbnsSignersPatch
import app.morphe.patches.messenger.misc.resignedtrust.ownSignersPatch
import app.morphe.patches.messenger.shared.CONTEXT
import app.morphe.patches.messenger.shared.FB_USER_SESSION
import app.morphe.patches.messenger.shared.SETTINGS_CLASS
import app.morphe.patches.messenger.shared.code
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.parameterRegister
import app.morphe.patches.messenger.shared.ref
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val TITLE_SHORTCUT_SPEC =
    "com_facebook_messaging_navigation_home_tabs_plugins_interfaces_tabtoolbartitleshortcut_TabToolbarTitleShortcutHandlerInterfaceSpec"

private fun Method.asksTitleShortcut(): Boolean =
    !AccessFlags.STATIC.isSet(accessFlags)
        && returnType == "V"
        && parameterTypes.map { it.toString() } == listOf(CONTEXT)
        && code().any { (it.ref() as? StringReference)?.string == TITLE_SHORTCUT_SPEC }

private fun Method.logoLongPressIndex(): Int {
    val instructions = code()
    if (!AccessFlags.PUBLIC.isSet(accessFlags)
        || AccessFlags.STATIC.isSet(accessFlags)
        || returnType != "V"
        || parameterTypes.map { it.toString() } != listOf(CONTEXT)
    ) throw PatchException("Tab title shortcut handler signature changed")
    if (instructions.count { (it.ref() as? StringReference)?.string == TITLE_SHORTCUT_SPEC } != 1) {
        throw PatchException("Tab title shortcut handler no longer asks plugin spec once")
    }
    if (instructions.any { it is OffsetInstruction } || implementation?.tryBlocks?.isNotEmpty() == true) {
        throw PatchException("Tab title shortcut handler no longer runs straight through")
    }
    if (instructions.lastOrNull()?.opcode != Opcode.RETURN_VOID) {
        throw PatchException("Tab title shortcut handler no longer ends with return-void")
    }
    val contextReg = parameterRegister(1)
    val overwritten = instructions.any { insn ->
        val written = (insn as? OneRegisterInstruction)?.registerA
        insn.opcode.setsRegister() && written != null
            && (written == contextReg || (insn.opcode.setsWideRegister() && written + 1 == contextReg))
    }
    if (overwritten) {
        throw PatchException("Tab title shortcut handler overwrites Context register")
    }
    return instructions.lastIndex
}

/**
 * Minimal settings hook for simpleApp Messenger patches.
 * Long-pressing the Messenger logo at the top of Chats opens the settings dialog.
 */
internal val messengerSettingsPatch = patch {
    dependsOn(messengerExtensionPatch, ownSignersPatch, fbnsSignersPatch)
    compatibleWith(*AppCompatibilities.messenger())

    executeBytecode {
        val handlers = messengerClasses().asSequence()
            .filter { type ->
                type.interfaces.size == 1 && type.instanceFields.map { it.type } == listOf(FB_USER_SESSION)
            }
            .flatMap { type -> type.methods.asSequence().filter { it.asksTitleShortcut() } }
            .toList()

        if (handlers.isEmpty()) {
            messengerLog.warning("No Messenger logo long-press handler found; settings dialog entry skipped.")
            return@executeBytecode
        }
        handlers.forEach { target ->
            try {
                val mutable = mutableClassDefBy(target.definingClass).methods.first {
                    it.name == target.name && it.parameterTypes == target.parameterTypes && it.returnType == target.returnType
                }
                val exit = mutable.logoLongPressIndex()
                mutable.addInstructions(exit, "invoke-static/range {p1 .. p1}, $SETTINGS_CLASS->logoLongPressed($CONTEXT)V")
            } catch (e: PatchException) {
                messengerLog.warning("Skipped logo long-press hook on ${target.definingClass}->${target.name}: ${e.message}")
            }
        }
    }
}
