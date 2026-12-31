/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/6375
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.youtube.misc.litho.filter

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.shared.misc.proto.RenderNextEnablementCheckFingerprint
import app.morphe.patches.youtube.misc.extension.sharedExtensionPatch
import app.morphe.patches.youtube.misc.proto.elementProtoParserHookPatch
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.cloneMutableAndPreserveParameters
import app.morphe.util.numberOfParameterRegistersLogical
import app.morphe.util.writeRegister
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/shared/patches/components/RenderNextFilterPatch;"

internal data class RenderNextCompatFlagBypass(
    val compatBranchIndex: Int,
    val compatFlagRegister: Int,
    val renderNextTargetIndex: Int,
)

private fun resolveBranchTargetIndex(instructions: List<Instruction>, branchIndex: Int): Int? {
    val instruction = instructions[branchIndex]
    if (instruction is BuilderOffsetInstruction) {
        return instruction.target.location.index
    }
    if (instruction is OffsetInstruction) {
        var currentOffset = 0
        val offsets = IntArray(instructions.size)
        for (i in instructions.indices) {
            offsets[i] = currentOffset
            currentOffset += instructions[i].codeUnits
        }
        val targetOffset = offsets[branchIndex] + instruction.codeOffset
        return offsets.indexOf(targetOffset).takeIf { it >= 0 }
    }
    return null
}

/**
 * Finds the ElementRendererCompatibilityOptions boolean (e.g. Lbibp;->k, proto field 24)
 * short-circuit that jumps directly to the same RenderNext target as the enablement check
 * before CodedInputStream.newInstance([BIIZ) and RenderNextEnablementCheck run.
 */
internal fun findRenderNextCompatFlagBypass(
    instructions: List<Instruction>,
    streamIndex: Int,
    checkIndex: Int,
): RenderNextCompatFlagBypass? {
    if (checkIndex + 2 >= instructions.size) return null
    val moveResult = instructions[checkIndex + 1]
    val checkBranch = instructions[checkIndex + 2]
    if (moveResult.opcode != Opcode.MOVE_RESULT || checkBranch.opcode != Opcode.IF_NEZ) return null
    if ((moveResult as OneRegisterInstruction).registerA != (checkBranch as OneRegisterInstruction).registerA) {
        return null
    }
    val renderNextTargetIndex = resolveBranchTargetIndex(instructions, checkIndex + 2) ?: return null

    for (i in (streamIndex - 1) downTo 0) {
        val branch = instructions[i]
        if (branch.opcode != Opcode.IF_NEZ) continue
        if (resolveBranchTargetIndex(instructions, i) != renderNextTargetIndex) continue

        val flagRegister = (branch as OneRegisterInstruction).registerA
        val flagWriteIndex = ((i - 1) downTo maxOf(0, i - 4)).firstOrNull { idx ->
            instructions[idx].writeRegister == flagRegister
        } ?: continue
        if (instructions[flagWriteIndex].opcode != Opcode.IGET_BOOLEAN) continue

        return RenderNextCompatFlagBypass(
            compatBranchIndex = i,
            compatFlagRegister = flagRegister,
            renderNextTargetIndex = renderNextTargetIndex,
        )
    }
    return null
}

internal fun applyRenderNextEnablementCallHook(
    method: MutableMethod,
    definingClass: MutableClass,
    streamIndex: Int,
    checkIndex: Int,
): MutableMethod {
    val streamInstruction = method.getInstruction<FiveRegisterInstruction>(streamIndex)
    val bytesRegister = streamInstruction.registerC
    val offsetRegister = streamInstruction.registerD
    val lengthRegister = streamInstruction.registerE
    val bypass = findRenderNextCompatFlagBypass(
        method.implementation!!.instructions,
        streamIndex,
        checkIndex,
    )

    if (bypass == null) {
        method.apply {
            // The length is read before the call, so update it from the returned byte array.
            // Also reset the offset to 0 whenever the returned array is empty so
            // CodedInputStream.newInstance([B, I, I, Z) can never throw IndexOutOfBoundsException.
            addInstructionsAtControlFlowLabel(
                streamIndex,
                """
                    invoke-static/range { v$bytesRegister .. v$bytesRegister }, $EXTENSION_CLASS->getRenderNextElement([B)[B
                    move-result-object v$bytesRegister
                    array-length v$lengthRegister, v$bytesRegister
                    if-nez v$lengthRegister, :morphe_keep_offset_$streamIndex
                    const/4 v$offsetRegister, 0x0
                    :morphe_keep_offset_$streamIndex
                    nop
                """
            )
        }
        return method
    }

    // Save the compatibility flag and prevent it from skipping getRenderNextElement.
    // Empty original input preserves the original compatibility-flag branch.
    // Filtered elements clear the offset and always fall through to check_stream.
    // Unfiltered elements use the compatibility flag for the fast-path: flag 1 jumps to
    // RenderNext; flag 0 falls through to check_stream.
    val savedCompatFlagRegister = method.implementation!!.registerCount
    val indexShift = method.numberOfParameterRegistersLogical
    val patchedMethod = method.cloneMutableAndPreserveParameters(definingClass)
    val shiftedCompatBranchIndex = bypass.compatBranchIndex + indexShift
    val shiftedStreamIndex = streamIndex + indexShift
    val shiftedRenderNextTargetIndex = bypass.renderNextTargetIndex + indexShift
    val renderNextTargetInstruction = patchedMethod.getInstruction(shiftedRenderNextTargetIndex)

    patchedMethod.replaceInstruction(
        shiftedCompatBranchIndex,
        "move/from16 v$savedCompatFlagRegister, v${bypass.compatFlagRegister}",
    )
    patchedMethod.addInstructionsAtControlFlowLabel(
        shiftedStreamIndex,
        """
            if-eqz v$lengthRegister, :morphe_compat_branch_$shiftedStreamIndex
            invoke-static/range { v$bytesRegister .. v$bytesRegister }, $EXTENSION_CLASS->getRenderNextElement([B)[B
            move-result-object v$bytesRegister
            array-length v$lengthRegister, v$bytesRegister
            if-nez v$lengthRegister, :morphe_unfiltered_$shiftedStreamIndex
            const/4 v$offsetRegister, 0x0
            goto :morphe_check_stream_$shiftedStreamIndex
            :morphe_unfiltered_$shiftedStreamIndex
            if-nez v$savedCompatFlagRegister, :morphe_render_next
            goto :morphe_check_stream_$shiftedStreamIndex
            :morphe_compat_branch_$shiftedStreamIndex
            if-nez v$savedCompatFlagRegister, :morphe_render_next
            :morphe_check_stream_$shiftedStreamIndex
            nop
        """,
        ExternalLabel("morphe_render_next", renderNextTargetInstruction),
    )
    return patchedMethod
}

/**
 * Draws elements matched by a Litho filter with Litho (or hides CSS-styled elements via
 * ElementProtoParserPatch) instead of letting RenderNext render them unfiltered.
 *
 * RenderNext keeps element trees in native code, so Litho component filters never see them.
 * YouTube checks the bytes of each list element to decide between RenderNext and Litho.
 * Hooking that check allows all registered Litho filters (including ShortsFilter) to inspect
 * RenderNext elements before RenderNext draws them.
 *
 * Note: ElementProtoParserPatch.onRenderNextCheck() intentionally stays only in
 * ElementConverterFingerprint (Lawbm;->a) and NOT in boolean-only helper callers (Lawbs;->a).
 * Lawbs;->a is not followed by Lawbi.<init> calling getHookedElement(), so calling
 * onRenderNextCheck() there would leave a stale HookedElement in ThreadLocal and let
 * hideCheckedElement() return true without ever emptying the element bytes.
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
                    invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->getRenderNextElement([B)[B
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
            applyRenderNextEnablementCallHook(
                match.method,
                match.classDef,
                match.instructionMatches.first().index,
                match.instructionMatches.last().index,
            )
        }
    }
}
