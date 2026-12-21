package app.morphe.patches.gboard.gestures

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patches.gboard.misc.extension.sharedExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructions
import app.morphe.util.findMutableMethodOf

private const val RUNTIME_CLASS = "Lapp/morphe/extension/gboard/gestures/SwipeDownHideRuntime;"
private const val LATIN_IME_SERVICE_CLASS = "Lcom/android/inputmethod/latin/LatinIME;"

@Suppress("unused")
val swipeDownHidePatch = bytecodePatch(
    name = "Swipe down to hide keyboard (Vuốt xuống ẩn bàn phím)",
    description = "Adds a GBrams-style downward swipe gesture anywhere on the keyboard to dismiss Gboard without triggering key presses.",
    default = true,
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith(*AppCompatibilities.gboard())

    execute {
        var cursorType: String? = LATIN_IME_SERVICE_CLASS
        var hookedStartInputView = false
        while (cursorType != null &&
            cursorType != "Landroid/inputmethodservice/InputMethodService;" &&
            !hookedStartInputView
        ) {
            val classDef = classDefByOrNull(cursorType) ?: break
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
            cursorType = classDef.superclass
        }

        if (!hookedStartInputView) {
            throw PatchException("Could not hook LatinIME.onStartInputView for SwipeDownHidePatch")
        }
    }
}
