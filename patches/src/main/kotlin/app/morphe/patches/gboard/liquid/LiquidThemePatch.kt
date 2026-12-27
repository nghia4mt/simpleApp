package app.morphe.patches.gboard.liquid

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.gboard.misc.extension.sharedExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsWithLabels
import app.morphe.util.findMutableMethodOf
import app.morphe.util.numberOfParameterRegisters
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val LIQUID_RUNTIME_CLASS =
    "Lapp/morphe/extension/gboard/liquid/LiquidThemeRuntime;"

private const val INPUT_VIEW_CLASS =
    "Lcom/google/android/libraries/inputmethod/inputview/InputView;"

private const val SOFT_KEY_VIEW_CLASS =
    "Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;"

private val OPTIONAL_POPUP_CLASSES = listOf(
    "Lcom/google/android/libraries/inputmethod/popup/MaterialRectangularPopupView;",
    "Lcom/google/android/libraries/inputmethod/popup/SilkRectangularPopupView;",
)

private fun BytecodePatchContext.hookAttach(
    classType: String,
    runtimeMethodName: String,
    required: Boolean,
) {
    val cls = classDefByOrNull(classType)
    if (cls == null) {
        if (required) {
            throw PatchException("Liquid theme: missing required class $classType")
        }
        return
    }
    val mutableClass: MutableClass = mutableClassDefBy(classType)
    val existing = cls.methods.firstOrNull {
        it.name == "onAttachedToWindow" && it.parameterTypes.isEmpty() && it.returnType == "V"
    }
    if (existing != null) {
        val method = mutableClass.findMutableMethodOf(existing)
        val instructions = method.implementation?.instructions?.toList()
            ?: throw PatchException("Liquid theme: $classType->onAttachedToWindow has no implementation")
        var hookedReturns = 0
        for (index in instructions.indices.reversed()) {
            if (instructions[index].opcode != Opcode.RETURN_VOID) continue
            method.replaceInstruction(
                index,
                "invoke-static/range { p0 .. p0 }, $LIQUID_RUNTIME_CLASS->$runtimeMethodName(Landroid/view/View;)V",
            )
            method.addInstructions(index + 1, "return-void")
            hookedReturns++
        }
        if (hookedReturns == 0) {
            throw PatchException("Liquid theme: no return-void found in $classType->onAttachedToWindow")
        }
    } else {
        val superClass = cls.superclass ?: "Landroid/view/View;"
        mutableClass.methods.add(
            ImmutableMethod(
                classType,
                "onAttachedToWindow",
                emptyList(),
                "V",
                AccessFlags.PROTECTED.value,
                null,
                null,
                MutableMethodImplementation(1),
            ).toMutable().apply {
                addInstructions(
                    0,
                    """
                        invoke-super/range { p0 .. p0 }, $superClass->onAttachedToWindow()V
                        invoke-static/range { p0 .. p0 }, $LIQUID_RUNTIME_CLASS->$runtimeMethodName(Landroid/view/View;)V
                        return-void
                    """.trimIndent(),
                )
            },
        )
    }
}

private fun BytecodePatchContext.hookSoftKeySetBackground() {
    val cls = classDefByOrNull(SOFT_KEY_VIEW_CLASS)
        ?: throw PatchException("Liquid theme: missing required class $SOFT_KEY_VIEW_CLASS")
    val mutableClass = mutableClassDefBy(SOFT_KEY_VIEW_CLASS)
    val existing = cls.methods.firstOrNull {
        it.name == "setBackgroundDrawable" &&
            it.returnType == "V" &&
            it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/graphics/drawable/Drawable;")
    }
    if (existing != null) {
        val method = mutableClass.findMutableMethodOf(existing)
        val impl = method.implementation
            ?: throw PatchException("Liquid theme: $SOFT_KEY_VIEW_CLASS->setBackgroundDrawable has no implementation")
        val localCount = impl.registerCount - method.numberOfParameterRegisters
        if (localCount < 1) {
            throw PatchException("Liquid theme: $SOFT_KEY_VIEW_CLASS->setBackgroundDrawable needs >= 1 local register")
        }
        method.addInstructionsWithLabels(
            0,
            """
                invoke-static/range { p0 .. p1 }, $LIQUID_RUNTIME_CLASS->shouldSwallowKeyBackground(Landroid/view/View;Landroid/graphics/drawable/Drawable;)Z
                move-result v0
                if-eqz v0, :liquid_keep_bg
                return-void
            """.trimIndent(),
            ExternalLabel("liquid_keep_bg", method.getInstruction(0)),
        )
    } else {
        val superClass = cls.superclass ?: "Landroid/view/View;"
        mutableClass.methods.add(
            ImmutableMethod(
                SOFT_KEY_VIEW_CLASS,
                "setBackgroundDrawable",
                listOf(ImmutableMethodParameter("Landroid/graphics/drawable/Drawable;", null, null)),
                "V",
                AccessFlags.PUBLIC.value,
                null,
                null,
                MutableMethodImplementation(3),
            ).toMutable().apply {
                addInstructionsWithLabels(
                    0,
                    """
                        invoke-static/range { p0 .. p1 }, $LIQUID_RUNTIME_CLASS->shouldSwallowKeyBackground(Landroid/view/View;Landroid/graphics/drawable/Drawable;)Z
                        move-result v0
                        if-eqz v0, :liquid_super_bg
                        return-void
                        :liquid_super_bg
                        invoke-super/range { p0 .. p1 }, $superClass->setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V
                        return-void
                    """.trimIndent(),
                )
            },
        )
    }
}

@Suppress("unused")
val liquidThemePatch = bytecodePatch(
    name = "Liquid theme",
    description = "Applies an Honor MagicOS-style liquid glass keyboard theme to Gboard " +
        "with a translucent light/dark glass fallback on other Android devices.",
    default = true,
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith(*AppCompatibilities.gboard())

    execute {
        val runtimeCls = classDefByOrNull(LIQUID_RUNTIME_CLASS)
            ?: throw PatchException("Liquid theme: missing extension class $LIQUID_RUNTIME_CLASS")
        val patchActiveMethod = runtimeCls.methods.singleOrNull {
            it.name == "isPatchActive" && it.parameterTypes.isEmpty() && it.returnType == "Z"
        } ?: throw PatchException("Liquid theme: missing $LIQUID_RUNTIME_CLASS->isPatchActive()Z")
        mutableClassDefBy(LIQUID_RUNTIME_CLASS).findMutableMethodOf(patchActiveMethod).returnEarly(true)

        hookAttach(INPUT_VIEW_CLASS, "onInputViewAttached", required = true)
        hookAttach(SOFT_KEY_VIEW_CLASS, "onKeyAttached", required = true)
        hookSoftKeySetBackground()

        for (popupClass in OPTIONAL_POPUP_CLASSES) {
            hookAttach(popupClass, "onPopupAttached", required = false)
        }
    }
}
