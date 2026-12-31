package app.morphe.patches.youtube.misc.litho.filter

import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.util.numberOfParameterRegistersLogical
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction12x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderNextCompatFlagBypassTest {
    private enum class RenderNextCaseTarget { RENDER_NEXT, CHECK_STREAM }

    private data class RenderNextCaseResult(
        val target: RenderNextCaseTarget,
        val offsetResetToZero: Boolean,
        val getRenderNextElementInvoked: Boolean,
    )

    private fun resolveTestBranchTarget(instructions: List<Instruction>, branchIndex: Int): Int? {
        val branch = instructions.getOrNull(branchIndex) as? OffsetInstruction ?: return null
        var codeUnits = 0
        val offsets = IntArray(instructions.size)
        instructions.forEachIndexed { index, instruction ->
            offsets[index] = codeUnits
            codeUnits += instruction.codeUnits
        }
        val targetOffset = offsets[branchIndex] + branch.codeOffset
        return offsets.indexOf(targetOffset).takeIf { it >= 0 }
    }
    private val compatOptionsField = ImmutableFieldReference("Lbibo;", "d", "Lbibp;")
    private val compatFlagField = ImmutableFieldReference("Lbibp;", "k", "Z")
    private val streamNewInstance = ImmutableMethodReference(
        "Lbefx;",
        "P",
        listOf("[B", "I", "I", "Z"),
        "Lbefx;",
    )
    private val renderNextCheck = ImmutableMethodReference(
        "Ladlv;",
        "J",
        listOf("Lbefx;"),
        "Z",
    )
    private val renderNextWrapper = ImmutableTypeReference("Lawew;")
    private val lithoWrapper = ImmutableTypeReference("Lawbi;")

    private fun wrapMutable(
        className: String,
        methodName: String,
        isStatic: Boolean,
        returnType: String,
        registerCount: Int,
        instructions: List<com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction>,
    ): MutableClass {
        val accessFlags = if (isStatic) {
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value
        } else {
            AccessFlags.PUBLIC.value or AccessFlags.FINAL.value
        }
        val method = ImmutableMethod(
            className,
            methodName,
            listOf(ImmutableMethodParameter("Lbibo;", null, null)),
            returnType,
            accessFlags,
            null,
            null,
            ImmutableMethodImplementation(registerCount, instructions, null, null),
        )
        return MutableClass(
            ImmutableClassDef(
                className,
                AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
                "Ljava/lang/Object;",
                null,
                null,
                null,
                null,
                listOf(method),
            )
        )
    }

    private fun executePatchedMethod(
        instructions: List<Instruction>,
        compatFlag: Int,
        originalLength: Int,
        returnedLength: Int,
        shiftedRenderNextTargetIndex: Int,
    ): RenderNextCaseResult {
        val callIndex = instructions.indexOfFirst {
            ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "getRenderNextElement"
        }
        assertTrue("Patched method missing getRenderNextElement", callIndex >= 0)

        val registers = mutableMapOf<Int, Int>()
        val savedCompatRegisters = mutableSetOf<Int>()
        instructions.take(callIndex).forEach {
            if (it.opcode == Opcode.MOVE_FROM16 && it is TwoRegisterInstruction) {
                registers[it.registerA] = compatFlag
                savedCompatRegisters += it.registerA
            }
        }
        instructions.forEachIndexed { index, instruction ->
            if (instruction.opcode == Opcode.IF_NEZ) {
                val target = resolveTestBranchTarget(instructions, index)
                if (target != null &&
                    instructions[target].opcode == Opcode.NEW_INSTANCE
                ) {
                    val branch = instruction as OneRegisterInstruction
                    registers[branch.registerA] = compatFlag
                    savedCompatRegisters += branch.registerA
                }
            }
        }

        val arrayLengthIndex = callIndex + 2
        val lengthRegister = if (
            arrayLengthIndex in instructions.indices &&
            instructions[arrayLengthIndex] is TwoRegisterInstruction
        ) {
            (instructions[arrayLengthIndex] as TwoRegisterInstruction).registerA
        } else {
            -1
        }

        val bypass = findRenderNextCompatFlagBypass(
            instructions,
            callIndex,
            callIndex + 4,
        )
        if (bypass != null) {
            registers[bypass.compatFlagRegister] = compatFlag
        }

        registers[lengthRegister] = originalLength
        var offset = 1
        var pc = callIndex - 1
        var getInvoked = false
        var returnedTarget: RenderNextCaseTarget? = null

        repeat(100) {
            if (returnedTarget != null || pc !in instructions.indices) return@repeat
            val instruction = instructions[pc]
            if (pc == callIndex) getInvoked = true
            when (instruction.opcode) {
                Opcode.IF_EQZ -> {
                    val register = (instruction as OneRegisterInstruction).registerA
                    val target = resolveTestBranchTarget(instructions, pc)
                    if ((registers[register] ?: 0) == 0) {
                        val compatBranch = instructions.indexOfLast { candidate ->
                            if (candidate.opcode != Opcode.IF_NEZ) false
                            else {
                                val candidateTarget = resolveTestBranchTarget(instructions,
                                    instructions.indexOf(candidate))
                                candidateTarget != null &&
                                    instructions[candidateTarget].opcode == Opcode.NEW_INSTANCE
                            }
                        }
                        pc = if (compatBranch >= 0) compatBranch else target ?: pc + 1
                    } else {
                        pc++
                    }
                }
                Opcode.IF_NEZ -> {
                    val register = (instruction as OneRegisterInstruction).registerA
                    val target = resolveTestBranchTarget(instructions, pc)
                    if ((registers[register] ?: 0) != 0) {
                        if (register in savedCompatRegisters) {
                            returnedTarget = RenderNextCaseTarget.RENDER_NEXT
                        } else {
                            pc = target ?: pc + 1
                        }
                    } else {
                        pc++
                    }
                }
                Opcode.GOTO -> {
                    val target = resolveTestBranchTarget(instructions, pc)
                    if (target != null &&
                        instructions[target].opcode == Opcode.NEW_INSTANCE
                    ) {
                        returnedTarget = RenderNextCaseTarget.RENDER_NEXT
                    } else if (target != null && instructions[target].opcode == Opcode.NOP) {
                        returnedTarget = RenderNextCaseTarget.CHECK_STREAM
                    } else {
                        pc = target ?: pc + 1
                    }
                }
                Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE -> {
                    val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                    if (reference?.name == "getRenderNextElement") {
                        getInvoked = true
                        registers[lengthRegister] = returnedLength
                    }
                    pc++
                }
                Opcode.MOVE_RESULT_OBJECT -> pc++
                Opcode.ARRAY_LENGTH -> {
                    val arrayLength = instruction as TwoRegisterInstruction
                    registers[arrayLength.registerA] = returnedLength
                    pc++
                }
                Opcode.CONST_4 -> {
                    // In this emitted block the only const/4 is offset = 0.
                    offset = 0
                    pc++
                }
                Opcode.NOP -> {
                    returnedTarget = RenderNextCaseTarget.CHECK_STREAM
                }
                else -> pc++
            }
        }

        return RenderNextCaseResult(
            returnedTarget ?: RenderNextCaseTarget.CHECK_STREAM,
            offset == 0,
            getInvoked,
        )
    }

    @Test
    fun `detects and patches Lawbm-shaped Lbibp k bypass`() {
        // Offsets (in 16-bit code units):
        // 0@0  iget-object v2, v7, Lbibo;->d (2)
        // 1@2  iget-boolean v2, v2, Lbibp;->k (2)
        // 2@4  if-nez v2 -> @17 (offset +13)
        // 3@6  array-length v2, v1 (1)
        // 4@7  const/4 v3, 0 (1)
        // 5@8  invoke-static Lbefx;->P(v1, v3, v2, v3) (3)
        // 6@11 move-result-object v1 (1)
        // 7@12 invoke-static Ladlv;->J(v1) (3)
        // 8@15 move-result v1 (1)
        // 9@16 if-nez v1 -> @17 (wait: 2 units -> @18!)
        // 10@18 new-instance v6, Lawbi; (2)
        // 11@20 return-object v6 (1)
        // 12@21 new-instance v6, Lawew; (2)
        // 13@23 return-object v6 (1)
        val instructions = listOf(
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 2, 7, compatOptionsField),
            ImmutableInstruction22c(Opcode.IGET_BOOLEAN, 2, 2, compatFlagField),
            ImmutableInstruction21t(Opcode.IF_NEZ, 2, 17), // 4 + 17 = 21
            ImmutableInstruction12x(Opcode.ARRAY_LENGTH, 2, 1),
            ImmutableInstruction11n(Opcode.CONST_4, 3, 0),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 4, 1, 3, 2, 3, 0, streamNewInstance),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 1, 0, 0, 0, 0, renderNextCheck),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
            ImmutableInstruction21t(Opcode.IF_NEZ, 1, 5), // 16 + 5 = 21
            ImmutableInstruction21c(Opcode.NEW_INSTANCE, 6, lithoWrapper),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 6),
            ImmutableInstruction21c(Opcode.NEW_INSTANCE, 6, renderNextWrapper),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 6),
        )
        val clazz = wrapMutable("Lawbm;", "a", isStatic = false, "Lawbi;", 8, instructions)
        val method = clazz.methods.single()

        val bypass = findRenderNextCompatFlagBypass(method.implementation!!.instructions, streamIndex = 5, checkIndex = 7)
        assertNotNull(bypass)
        assertEquals(2, bypass!!.compatBranchIndex)
        assertEquals(2, bypass.compatFlagRegister)
        assertEquals(12, bypass.renderNextTargetIndex)

        val patched = applyRenderNextEnablementCallHook(method, clazz, streamIndex = 5, checkIndex = 7)
        val patchedInsns = patched.implementation!!.instructions
        assertEquals(10, patched.implementation!!.registerCount)
        assertEquals(Opcode.MOVE_FROM16, patchedInsns[4].opcode)
        assertTrue(
            patchedInsns.any {
                ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "getRenderNextElement"
            }
        )
        assertTrue(patchedInsns.any { it.opcode == Opcode.NEW_INSTANCE })
    }

    @Test
    fun `detects and patches Lawbs-shaped Lbibp k bypass`() {
        // Offsets:
        // 0@0  iget-object v0, v3, Lbibo;->d (2)
        // 1@2  iget-boolean v0, v0, Lbibp;->k (2)
        // 2@4  const/4 v1, 1 (1)
        // 3@5  if-nez v0 -> @19 (offset +14)
        // 4@7  array-length v0, v3 (1)
        // 5@8  const/4 v2, 0 (1)
        // 6@9  invoke-static Lbefx;->P(v3, v2, v0, v2) (3)
        // 7@12 move-result-object v3 (1)
        // 8@13 invoke-static Ladlv;->J(v3) (3)
        // 9@16 move-result v3 (1)
        // 10@17 if-nez v3 -> @19 (offset +2)
        // 11@19 move v1, v2 (1) -> wait: 10@17 is 2 units so 11@19! Target should be 12@20!
        val instructions = listOf(
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 3, compatOptionsField),
            ImmutableInstruction22c(Opcode.IGET_BOOLEAN, 0, 0, compatFlagField),
            ImmutableInstruction11n(Opcode.CONST_4, 1, 1),
            ImmutableInstruction21t(Opcode.IF_NEZ, 0, 15), // 5 + 15 = 20
            ImmutableInstruction12x(Opcode.ARRAY_LENGTH, 0, 3),
            ImmutableInstruction11n(Opcode.CONST_4, 2, 0),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 4, 3, 2, 0, 2, 0, streamNewInstance),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 3),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 3, 0, 0, 0, 0, renderNextCheck),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 3),
            ImmutableInstruction21t(Opcode.IF_NEZ, 3, 3), // 17 + 3 = 20
            ImmutableInstruction12x(Opcode.MOVE, 1, 2),
            ImmutableInstruction11x(Opcode.RETURN, 1),
        )
        val clazz = wrapMutable("Lawbs;", "a", isStatic = true, "Z", 4, instructions)
        val method = clazz.methods.single()

        val bypass = findRenderNextCompatFlagBypass(method.implementation!!.instructions, streamIndex = 6, checkIndex = 8)
        assertNotNull(bypass)
        assertEquals(3, bypass!!.compatBranchIndex)
        assertEquals(0, bypass.compatFlagRegister)
        assertEquals(12, bypass.renderNextTargetIndex)

        val patched = applyRenderNextEnablementCallHook(method, clazz, streamIndex = 6, checkIndex = 8)
        val patchedInsns = patched.implementation!!.instructions
        assertEquals(5, patched.implementation!!.registerCount)
        assertEquals(Opcode.MOVE_FROM16, patchedInsns[4].opcode)
        assertTrue(
            patchedInsns.any {
                ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "getRenderNextElement"
            }
        )
    }

    @Test
    fun `compat bypass has exact semantic branches for both shapes and all six cases`() {
        val lawbmInstructions = listOf(
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 2, 7, compatOptionsField),
            ImmutableInstruction22c(Opcode.IGET_BOOLEAN, 2, 2, compatFlagField),
            ImmutableInstruction21t(Opcode.IF_NEZ, 2, 17),
            ImmutableInstruction12x(Opcode.ARRAY_LENGTH, 2, 1),
            ImmutableInstruction11n(Opcode.CONST_4, 3, 0),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 4, 1, 3, 2, 3, 0, streamNewInstance),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 1, 0, 0, 0, 0, renderNextCheck),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
            ImmutableInstruction21t(Opcode.IF_NEZ, 1, 5),
            ImmutableInstruction21c(Opcode.NEW_INSTANCE, 6, lithoWrapper),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 6),
            ImmutableInstruction21c(Opcode.NEW_INSTANCE, 6, renderNextWrapper),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 6),
        )
        val lawbsInstructions = listOf(
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 3, compatOptionsField),
            ImmutableInstruction22c(Opcode.IGET_BOOLEAN, 0, 0, compatFlagField),
            ImmutableInstruction11n(Opcode.CONST_4, 1, 1),
            ImmutableInstruction21t(Opcode.IF_NEZ, 0, 15),
            ImmutableInstruction12x(Opcode.ARRAY_LENGTH, 0, 3),
            ImmutableInstruction11n(Opcode.CONST_4, 2, 0),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 4, 3, 2, 0, 2, 0, streamNewInstance),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 3),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 3, 0, 0, 0, 0, renderNextCheck),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 3),
            ImmutableInstruction21t(Opcode.IF_NEZ, 3, 3),
            ImmutableInstruction12x(Opcode.MOVE, 1, 2),
            ImmutableInstruction11x(Opcode.RETURN, 1),
        )

        listOf(
            Triple("Lawbm", lawbmInstructions, 5 to 7),
            Triple("Lawbs", lawbsInstructions, 6 to 8),
        ).forEach { (shape, instructions, indices) ->
            val (streamIndex, checkIndex) = indices
            val returnType = if (shape == "Lawbm") "Lawbi;" else "Z"
            val registerCount = if (shape == "Lawbm") 8 else 4
            val clazz = wrapMutable("L$shape;", "a", shape == "Lawbs", returnType, registerCount, instructions)
            val patched = applyRenderNextEnablementCallHook(
                clazz.methods.single(),
                clazz,
                streamIndex,
                checkIndex,
            )
            val patchedInsns = patched.implementation!!.instructions
            val callIndex = patchedInsns.indexOfFirst {
                ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "getRenderNextElement"
            }
            assertTrue("$shape missing getRenderNextElement", callIndex >= 0)

            assertEquals(Opcode.IF_EQZ, patchedInsns[callIndex - 1].opcode)
            assertEquals(Opcode.INVOKE_STATIC_RANGE, patchedInsns[callIndex].opcode)
            assertEquals(Opcode.MOVE_RESULT_OBJECT, patchedInsns[callIndex + 1].opcode)
            assertEquals(Opcode.ARRAY_LENGTH, patchedInsns[callIndex + 2].opcode)
            assertEquals(Opcode.IF_NEZ, patchedInsns[callIndex + 3].opcode)
            assertEquals(Opcode.CONST_4, patchedInsns[callIndex + 4].opcode)
            assertEquals(Opcode.GOTO, patchedInsns[callIndex + 5].opcode)
            assertEquals(Opcode.IF_NEZ, patchedInsns[callIndex + 6].opcode)
            assertEquals(Opcode.GOTO, patchedInsns[callIndex + 7].opcode)
            assertEquals(Opcode.IF_NEZ, patchedInsns[callIndex + 8].opcode)
            assertEquals(Opcode.NOP, patchedInsns[callIndex + 9].opcode)

            val bypass = findRenderNextCompatFlagBypass(instructions, streamIndex, checkIndex)!!
            val shiftedRenderNextTargetIndex =
                bypass.renderNextTargetIndex + patched.numberOfParameterRegistersLogical

            val cases = listOf(
                Triple(0, 0, 0),
                Triple(1, 0, 0),
                Triple(0, 3, 0),
                Triple(1, 3, 0),
                Triple(0, 3, 3),
                Triple(1, 3, 3),
            )
            cases.forEach { (compatFlag, originalLength, returnedLength) ->
                val result = executePatchedMethod(
                    patchedInsns,
                    compatFlag,
                    originalLength,
                    returnedLength,
                    shiftedRenderNextTargetIndex,
                )
                val expectedTarget = when {
                    originalLength == 0 -> if (compatFlag != 0)
                        RenderNextCaseTarget.RENDER_NEXT else RenderNextCaseTarget.CHECK_STREAM
                    returnedLength == 0 -> RenderNextCaseTarget.CHECK_STREAM
                    compatFlag != 0 -> RenderNextCaseTarget.RENDER_NEXT
                    else -> RenderNextCaseTarget.CHECK_STREAM
                }
                assertEquals(
                    "$shape target compat=$compatFlag orig=$originalLength returned=$returnedLength",
                    expectedTarget,
                    result.target,
                )
                assertEquals(
                    "$shape getRenderNextElement compat=$compatFlag orig=$originalLength returned=$returnedLength",
                    originalLength != 0,
                    result.getRenderNextElementInvoked,
                )
                assertEquals(
                    "$shape offset",
                    returnedLength == 0 && originalLength != 0,
                    result.offsetResetToZero,
                )
            }
        }
    }

    @Test
    fun `returns null when no compat flag short-circuit exists or target differs`() {
        val noBypass = listOf(
            ImmutableInstruction12x(Opcode.ARRAY_LENGTH, 2, 1),
            ImmutableInstruction11n(Opcode.CONST_4, 3, 0),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 4, 1, 3, 2, 3, 0, streamNewInstance),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 1, 0, 0, 0, 0, renderNextCheck),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
            ImmutableInstruction21t(Opcode.IF_NEZ, 1, 3),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val legacyClass = wrapMutable("Llegacy;", "a", isStatic = true, "V", 4, noBypass)
        assertNull(findRenderNextCompatFlagBypass(noBypass, streamIndex = 2, checkIndex = 4))
        val patchedLegacy = applyRenderNextEnablementCallHook(
            legacyClass.methods.single(),
            legacyClass,
            streamIndex = 2,
            checkIndex = 4,
        )
        assertTrue(
            patchedLegacy.implementation!!.instructions.any {
                ((it as? ReferenceInstruction)?.reference as? MethodReference)?.name == "getRenderNextElement"
            }
        )

        val wrongTarget = listOf(
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 2, 4, compatOptionsField),
            ImmutableInstruction22c(Opcode.IGET_BOOLEAN, 2, 2, compatFlagField),
            ImmutableInstruction21t(Opcode.IF_NEZ, 2, 13), // jumps to index 8, not 9
            ImmutableInstruction12x(Opcode.ARRAY_LENGTH, 2, 1),
            ImmutableInstruction11n(Opcode.CONST_4, 3, 0),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 4, 1, 3, 2, 3, 0, streamNewInstance),
            ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1),
            ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 1, 0, 0, 0, 0, renderNextCheck),
            ImmutableInstruction11x(Opcode.MOVE_RESULT, 1),
            ImmutableInstruction21t(Opcode.IF_NEZ, 1, 3), // jumps to index 11
            ImmutableInstruction10x(Opcode.RETURN_VOID),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        assertNull(findRenderNextCompatFlagBypass(wrongTarget, streamIndex = 5, checkIndex = 7))
    }
}
