package app.morphe.patches.facebook.feed.reels

import app.morphe.patches.facebook.feed.body
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private fun isCallTo(call: MethodReference, target: Method): Boolean =
    call.definingClass == target.definingClass &&
        call.name == target.name &&
        call.returnType == target.returnType &&
        call.parameterTypes.map(CharSequence::toString) == target.parameterTypes.map(CharSequence::toString)

internal fun callsMethod(method: Method, target: Method): Boolean = method.body().any { instruction ->
    ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.let { isCallTo(it, target) } == true
}
