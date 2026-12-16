package app.morphe.patches.facebook.media.resume

import app.morphe.patcher.extensions.InstructionExtensions.instructions
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val TRACK_START = "maybeTrackVideoStart"
internal const val VIDEO_PLAYER_PARAMS = "Lcom/facebook/video/engine/api/VideoPlayerParams;"
private const val STRING = "Ljava/lang/String;"

private fun Method.isStatic() = AccessFlags.STATIC.isSet(accessFlags)
private fun Method.parameters() = parameterTypes.map(CharSequence::toString)

internal fun trackers(owner: ClassDef, name: String, trigger: String): List<Method> = owner.methods.filter {
    it.name == name && !it.isStatic() && it.returnType == "V" && it.parameters() == listOf(trigger) &&
        it.implementation != null
}

internal fun paramsGetters(owner: ClassDef): List<Method> = owner.methods.filter {
    !it.isStatic() && it.parameterTypes.isEmpty() && it.returnType == VIDEO_PLAYER_PARAMS && it.implementation != null
}

internal fun reportedValues(dump: Method): Map<String, FieldReference> {
    val owner = dump.definingClass
    val strings = HashMap<Int, String>()
    val fields = HashMap<Int, FieldReference>()
    val reported = LinkedHashMap<String, FieldReference>()
    var converted: FieldReference? = null
    for (instruction in dump.implementation?.instructions ?: return emptyMap()) {
        val ref = (instruction as? ReferenceInstruction)?.reference
        when (instruction.opcode) {
            Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO ->
                strings[(instruction as OneRegisterInstruction).registerA] = (ref as StringReference).string
            Opcode.IGET, Opcode.IGET_BOOLEAN, Opcode.IGET_BYTE, Opcode.IGET_CHAR,
            Opcode.IGET_SHORT, Opcode.IGET_WIDE, Opcode.IGET_OBJECT -> {
                val field = ref as FieldReference
                if (field.definingClass == owner) {
                    fields[(instruction as TwoRegisterInstruction).registerA] = field
                }
            }
            Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE -> {
                val call = ref as? MethodReference ?: continue
                if (call.definingClass == "Ljava/lang/String;" && call.name == "valueOf" && call.parameterTypes.size == 1) {
                    val reg = (instruction as? com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction)?.registerC
                        ?: (instruction as? com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction)?.startRegister
                    converted = reg?.let(fields::get)
                }
            }
            Opcode.MOVE_RESULT_OBJECT -> {
                val reg = (instruction as OneRegisterInstruction).registerA
                if (converted != null) {
                    fields[reg] = converted
                    converted = null
                }
            }
            Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE,
            Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE -> {
                val call = ref as? MethodReference ?: continue
                if (call.name == "put" && call.parameterTypes.map(CharSequence::toString) == listOf(STRING, STRING)) {
                    val regs = when (instruction) {
                        is com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction ->
                            listOf(instruction.registerD, instruction.registerE)
                        is com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction ->
                            listOf(instruction.startRegister + 1, instruction.startRegister + 2)
                        else -> continue
                    }
                    val key = strings[regs[0]]
                    val field = fields[regs[1]]
                    if (key != null && field != null) reported[key] = field
                }
            }
            else -> {}
        }
    }
    return reported
}
