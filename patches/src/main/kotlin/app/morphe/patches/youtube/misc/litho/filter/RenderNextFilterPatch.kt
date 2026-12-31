/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/6375
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.youtube.misc.litho.filter

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patches.shared.misc.proto.RenderNextEnablementCheckFingerprint
import app.morphe.patches.youtube.misc.extension.sharedExtensionPatch
import app.morphe.patches.youtube.misc.proto.elementProtoParserHookPatch
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/shared/patches/components/RenderNextFilterPatch;"

/**
 * Draws elements matched by a Litho filter with Litho (or hides CSS-styled elements via
 * ElementProtoParserPatch) instead of letting RenderNext render them unfiltered.
 *
 * RenderNext keeps element trees in native code, so Litho component filters never see them.
 * YouTube checks the bytes of each list element to decide between RenderNext and Litho.
 * Hooking that check allows all registered Litho filters (including ShortsFilter) to inspect
 * RenderNext elements before RenderNext draws them.
 */
internal val renderNextFilterPatch = patch(
    description = "Draws the elements that a Litho filter hides with Litho instead of RenderNext."
) {
    dependsOn(
        sharedExtensionPatch,
        elementProtoParserHookPatch
    )

    execute {
        val enablementCheck = RenderNextEnablementCheckFingerprint.method

        // 20.26 checks the bytes of the element directly.
        if (enablementCheck.parameterTypes.firstOrNull() == "[B") {
            enablementCheck.addInstructions(
                0,
                """
                    invoke-static { p0 }, $EXTENSION_CLASS->getRenderNextElement([B)[B
                    move-result-object p0
                """
            )
            return@execute
        }

        // Later versions (including 21.50/21.51) check an input stream constructed from the bytes.
        renderNextEnablementCheckCallFingerprint(
            enablementCheck.definingClass,
            enablementCheck.name
        ).matchAll().forEach { match ->
            match.method.apply {
                val index = match.instructionMatches.first().index
                val instruction = getInstruction<FiveRegisterInstruction>(index)
                val bytesRegister = instruction.registerC
                val lengthRegister = instruction.registerE

                // The length is read before the call, so update it from the returned byte array.
                addInstructions(
                    index,
                    """
                        invoke-static { v$bytesRegister }, $EXTENSION_CLASS->getRenderNextElement([B)[B
                        move-result-object v$bytesRegister
                        array-length v$lengthRegister, v$bytesRegister
                    """
                )
            }
        }
    }
}
