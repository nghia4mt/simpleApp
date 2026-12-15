package app.morphe.patches.youtube.ad

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

internal fun MutableMethod.injectHideViewCall(
    moveIndex: Int,
    classDescriptor: String,
    targetMethod: String,
) = injectHideViewCall(
    moveIndex + 1,
    getInstruction<OneRegisterInstruction>(moveIndex).registerA,
    classDescriptor,
    targetMethod
)

internal fun MutableMethod.injectHideViewCall(
    insertIndex: Int,
    viewRegister: Int,
    classDescriptor: String,
    targetMethod: String,
) = addInstruction(
    insertIndex,
    "invoke-static { v$viewRegister }, $classDescriptor->$targetMethod(Landroid/view/View;)V",
)
