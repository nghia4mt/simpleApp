package app.morphe.patches.gboard.shortcuts

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.gboard.misc.extension.sharedExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructions
import app.morphe.util.addInstructionsWithLabels
import app.morphe.util.findMutableMethodOf
import app.morphe.util.getReference
import app.morphe.util.numberOfParameterRegisters
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val RUNTIME_CLASS = "Lapp/morphe/extension/gboard/shortcuts/TextShortcutsRuntime;"
private const val LATIN_IME_CLASS = "Lcom/google/android/apps/inputmethod/libs/latin5/LatinIme;"
private const val LATIN_IME_SERVICE_CLASS = "Lcom/android/inputmethod/latin/LatinIME;"

private object LatinImeHandleEventFingerprint : Fingerprint(
    definingClass = LATIN_IME_CLASS,
    returnType = "Z",
    custom = { method, _ ->
        method.parameterTypes.size == 1 &&
            method.parameterTypes.first().startsWith("L") &&
            method.implementation?.instructions?.any { insn ->
                insn is NarrowLiteralInstruction && insn.narrowLiteral == -0x27cc
            } == true
    },
)

@Suppress("unused")
val textShortcutsPatch = bytecodePatch(
    name = "Text shortcuts (Gõ tắt)",
    description = "Adds customizable text shortcuts (e.g. 'ko' -> 'không') with Space/punctuation " +
        "auto-expansion, Backspace undo, and an in-app editor in Gboard Settings. Adapted from GBrams.",
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith(*AppCompatibilities.gboard())

    execute {
        // 1. Hook LatinIME (InputMethodService) lifecycle: onCreate() and onStartInputView(EditorInfo, boolean).
        var cursorType: String? = LATIN_IME_SERVICE_CLASS
        var hookedCreate = false
        var hookedStartInputView = false
        while (cursorType != null &&
            cursorType != "Landroid/inputmethodservice/InputMethodService;" &&
            (!hookedCreate || !hookedStartInputView)
        ) {
            val classDef = classDefByOrNull(cursorType) ?: break
            if (!hookedCreate) {
                val onCreate = classDef.methods.firstOrNull {
                    it.name == "onCreate" && it.parameterTypes.isEmpty() && it.returnType == "V"
                }
                if (onCreate != null) {
                    val mutable = mutableClassDefBy(cursorType).findMutableMethodOf(onCreate)
                    val retIdx = mutable.implementation?.instructions?.indexOfLast { it.opcode == Opcode.RETURN_VOID } ?: -1
                    if (retIdx >= 0) {
                        mutable.addInstructions(
                            retIdx,
                            "invoke-static/range { p0 .. p0 }, $RUNTIME_CLASS->onServiceCreated(Landroid/inputmethodservice/InputMethodService;)V",
                        )
                        hookedCreate = true
                    }
                }
            }
            if (!hookedStartInputView) {
                val onStartInputView = classDef.methods.firstOrNull {
                    it.name == "onStartInputView" &&
                        it.returnType == "V" &&
                        it.parameterTypes == listOf("Landroid/view/inputmethod/EditorInfo;", "Z")
                }
                if (onStartInputView != null) {
                    val mutable = mutableClassDefBy(cursorType).findMutableMethodOf(onStartInputView)
                    mutable.addInstructions(
                        0,
                        "invoke-static/range { p0 .. p1 }, $RUNTIME_CLASS->onStartInputView(Landroid/inputmethodservice/InputMethodService;Landroid/view/inputmethod/EditorInfo;)V",
                    )
                    hookedStartInputView = true
                }
            }
            cursorType = classDef.superclass
        }

        if (!hookedCreate || !hookedStartInputView) {
            throw PatchException(
                "Could not hook LatinIME lifecycle (onCreate=$hookedCreate, onStartInputView=$hookedStartInputView)",
            )
        }

        // 2. Hook LatinIme.handle(Event) to intercept trigger keys (Space/Enter/punctuation) and Backspace undo.
        val handleEvent = LatinImeHandleEventFingerprint.method
        val eventType = handleEvent.parameterTypes.first()
        val instructions = handleEvent.implementation?.instructions
            ?: throw PatchException("LatinIme.handle(Event) has no implementation")

        // Find Event -> KeyData[] field accessed in handle(Event).
        val keyDataArrayField = instructions.firstNotNullOfOrNull { insn ->
            if (insn.opcode != Opcode.IGET_OBJECT) return@firstNotNullOfOrNull null
            val ref = insn.getReference<FieldReference>() ?: return@firstNotNullOfOrNull null
            if (ref.definingClass == eventType && ref.type.startsWith("[L")) ref else null
        } ?: throw PatchException("Could not resolve KeyData[] field on $eventType")

        val keyDataClass = keyDataArrayField.type.removePrefix("[")

        // Find KeyData.keyCode (I) accessed in handle(Event).
        val keyCodeField = instructions.firstNotNullOfOrNull { insn ->
            if (insn.opcode != Opcode.IGET) return@firstNotNullOfOrNull null
            val ref = insn.getReference<FieldReference>() ?: return@firstNotNullOfOrNull null
            if (ref.definingClass == keyDataClass && ref.type == "I") ref else null
        } ?: throw PatchException("Could not resolve keyCode field on $keyDataClass")

        // Find KeyData.data (Ljava/lang/Object;) on KeyData class.
        val keyDataClassDef = classDefByOrNull(keyDataClass)
            ?: throw PatchException("Could not find KeyData class $keyDataClass")
        val keyDataObjectField = keyDataClassDef.instanceFields.firstOrNull {
            it.type == "Ljava/lang/Object;"
        }

        val registerCount = handleEvent.implementation!!.registerCount
        val localCount = registerCount - handleEvent.numberOfParameterRegisters
        if (localCount < 3) {
            throw PatchException("LatinIme.handle(Event) has too few local registers ($localCount)")
        }

        val loadDataInsn = if (keyDataObjectField != null) {
            "iget-object v2, v0, $keyDataClass->${keyDataObjectField.name}:Ljava/lang/Object;"
        } else {
            "const/4 v2, 0x0"
        }

        handleEvent.addInstructionsWithLabels(
            0,
            """
                move-object/from16 v0, p1
                if-eqz v0, :morphe_sc_skip
                iget-object v0, v0, $eventType->${keyDataArrayField.name}:${keyDataArrayField.type}
                if-eqz v0, :morphe_sc_skip
                array-length v1, v0
                if-lez v1, :morphe_sc_skip
                const/4 v2, 0x0
                aget-object v0, v0, v2
                if-eqz v0, :morphe_sc_skip
                iget v1, v0, $keyDataClass->${keyCodeField.name}:I
                $loadDataInsn
                invoke-static { v1, v2 }, $RUNTIME_CLASS->maybeHandleKeyEvent(ILjava/lang/Object;)Z
                move-result v0
                if-eqz v0, :morphe_sc_skip
                const/4 v0, 0x1
                return v0
            """,
            ExternalLabel("morphe_sc_skip", handleEvent.getInstruction(0)),
        )
    }
}
