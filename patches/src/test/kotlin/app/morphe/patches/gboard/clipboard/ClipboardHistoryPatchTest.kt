package app.morphe.patches.gboard.clipboard

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardHistoryPatchTest {

    @Test
    fun `validateClipboardTargets passes for valid 18_8_3 target graph and alternate instant or list types`() {
        val defaultGraph = validTargetGraph()
        validateClipboardTargets { defaultGraph[it] }

        val altGraph = validTargetGraph(
            timestampFieldType = "J",
            adapterListType = "Ljava/util/ArrayList;",
            primaryTimestampReturn = "Ljava/lang/Long;",
        )
        validateClipboardTargets { altGraph[it] }
    }

    @Test
    fun `validateClipboardTargets fails fast on missing classes wrong types or signatures`() {
        val base = validTargetGraph()

        // Missing class.
        assertThrows(PatchException::class.java) {
            validateClipboardTargets { if (it == CLIPBOARD_DATA_HANDLER_CLASS) null else base[it] }
        }

        // Wrong field type on fqz.e.
        val badTimestamp = base.toMutableMap().apply {
            put(
                CLIPBOARD_ITEM_CLASS,
                classDef(
                    CLIPBOARD_ITEM_CLASS,
                    fields = listOf(
                        field(CLIPBOARD_ITEM_CLASS, "a", CLIPBOARD_ITEM_CLASS, isStatic = true),
                        field(CLIPBOARD_ITEM_CLASS, "b", CLIPBOARD_ITEM_CLASS, isStatic = true),
                        field(CLIPBOARD_ITEM_CLASS, "c", CLIPBOARD_ITEM_CLASS, isStatic = true),
                        field(CLIPBOARD_ITEM_CLASS, "e", "Ljava/lang/String;"),
                    ),
                    methods = listOf(
                        method(CLIPBOARD_ITEM_CLASS, "n", emptyList(), "Z"),
                        method(CLIPBOARD_ITEM_CLASS, "o", emptyList(), "Z"),
                    ),
                ),
            )
        }
        assertThrows(PatchException::class.java) {
            validateClipboardTargets { badTimestamp[it] }
        }

        // Wrong method signature on fsg.d.
        val badQueryUtils = base.toMutableMap().apply {
            put(
                CLIPBOARD_QUERY_UTILS_CLASS,
                classDef(
                    CLIPBOARD_QUERY_UTILS_CLASS,
                    methods = listOf(
                        method(
                            CLIPBOARD_QUERY_UTILS_CLASS,
                            "d",
                            listOf("Landroid/content/Context;", "I"),
                            "Landroid/net/Uri;",
                            isStatic = true,
                        ),
                        method(
                            CLIPBOARD_QUERY_UTILS_CLASS,
                            "h",
                            listOf("Landroid/content/Context;", "Ljava/util/List;"),
                            "V",
                            isStatic = true,
                        ),
                        method(
                            CLIPBOARD_QUERY_UTILS_CLASS,
                            "j",
                            listOf(
                                "Landroid/content/Context;",
                                "Ljava/lang/String;",
                                "[Ljava/lang/String;",
                                "Ljava/lang/String;",
                            ),
                            "Ljava/util/List;",
                            isStatic = true,
                        ),
                    ),
                ),
            )
        }
        assertThrows(PatchException::class.java) {
            validateClipboardTargets { badQueryUtils[it] }
        }

        // Missing n(I)V in adapter superclass chain.
        val missingSuperNotify = base.toMutableMap().apply {
            put("Ljx;", classDef("Ljx;", superClass = "Ljava/lang/Object;"))
        }
        assertThrows(PatchException::class.java) {
            validateClipboardTargets { missingSuperNotify[it] }
        }

        // Hook target with zero local registers.
        val noLocalsPrune = base.toMutableMap().apply {
            put(
                CLIPBOARD_DATA_HANDLER_CLASS,
                classDef(
                    CLIPBOARD_DATA_HANDLER_CLASS,
                    fields = listOf(
                        field(CLIPBOARD_DATA_HANDLER_CLASS, "b", "Landroid/content/Context;"),
                        field(CLIPBOARD_DATA_HANDLER_CLASS, "e", "Z"),
                        field(
                            CLIPBOARD_DATA_HANDLER_CLASS,
                            "f",
                            "Ljava/util/concurrent/atomic/AtomicInteger;",
                        ),
                    ),
                    methods = listOf(
                        method(
                            CLIPBOARD_DATA_HANDLER_CLASS,
                            "a",
                            listOf("Landroid/content/Context;"),
                            "J",
                            isStatic = true,
                        ),
                        method(
                            CLIPBOARD_DATA_HANDLER_CLASS,
                            "A",
                            listOf("Landroid/net/Uri;", "I"),
                            "Landroid/database/Cursor;",
                        ),
                        method(
                            CLIPBOARD_DATA_HANDLER_CLASS,
                            "B",
                            listOf("Landroid/database/Cursor;"),
                            "V",
                        ),
                        method(CLIPBOARD_DATA_HANDLER_CLASS, "h", emptyList(), "V", registerCount = 1),
                    ),
                ),
            )
        }
        assertThrows(PatchException::class.java) {
            validateClipboardTargets { noLocalsPrune[it] }
        }
    }

    @Test
    fun `apply hooks inject expected guard opcodes preserve original body and reject invalid targets`() {
        val pruneMethod = mutableMethod(CLIPBOARD_DATA_HANDLER_CLASS, "h", "V", registerCount = 2)
        applyClipboardPruneHook(pruneMethod)
        assertHookedVoidMethod(pruneMethod, "handleCustomPrune")
        assertThrows(PatchException::class.java) { applyClipboardPruneHook(pruneMethod) }

        val trimMethod = mutableMethod(CLIPBOARD_ADAPTER_CLASS, "F", "V", registerCount = 2)
        applyClipboardTrimHook(trimMethod)
        assertHookedVoidMethod(trimMethod, "handleCustomTrim")
        assertThrows(PatchException::class.java) { applyClipboardTrimHook(trimMethod) }

        val loaderMethod = mutableMethod(
            CLIPBOARD_LOADER_CALLABLE_CLASS,
            "call",
            "Ljava/lang/Object;",
            registerCount = 2,
        )
        applyClipboardLoaderHook(loaderMethod)
        val loaderInsns = loaderMethod.implementation!!.instructions.toList()
        assertEquals(Opcode.INVOKE_STATIC_RANGE, loaderInsns[0].opcode)
        val loaderRef = (loaderInsns[0] as ReferenceInstruction).reference as MethodReference
        assertEquals(CLIPBOARD_RUNTIME_CLASS, loaderRef.definingClass)
        assertEquals("maybeBuildLoaderResult", loaderRef.name)
        assertEquals(Opcode.MOVE_RESULT_OBJECT, loaderInsns[1].opcode)
        assertEquals(0, (loaderInsns[1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.IF_EQZ, loaderInsns[2].opcode)
        assertEquals(4, resolveBranchTarget(loaderInsns, 2))
        assertEquals(Opcode.RETURN_OBJECT, loaderInsns[3].opcode)
        assertEquals(Opcode.RETURN_VOID, loaderInsns[4].opcode)
        assertThrows(PatchException::class.java) { applyClipboardLoaderHook(loaderMethod) }

        // Insufficient local registers rejected.
        val noLocals = mutableMethod(CLIPBOARD_DATA_HANDLER_CLASS, "h", "V", registerCount = 1)
        assertThrows(PatchException::class.java) { applyClipboardPruneHook(noLocals) }
    }

    private fun assertHookedVoidMethod(method: MutableMethod, expectedRuntimeName: String) {
        val insns = method.implementation!!.instructions.toList()
        assertEquals(Opcode.INVOKE_STATIC_RANGE, insns[0].opcode)
        val ref = (insns[0] as ReferenceInstruction).reference as MethodReference
        assertEquals(CLIPBOARD_RUNTIME_CLASS, ref.definingClass)
        assertEquals(expectedRuntimeName, ref.name)
        assertEquals(Opcode.MOVE_RESULT, insns[1].opcode)
        assertEquals(0, (insns[1] as OneRegisterInstruction).registerA)
        assertEquals(Opcode.IF_EQZ, insns[2].opcode)
        assertEquals(4, resolveBranchTarget(insns, 2))
        assertEquals(Opcode.RETURN_VOID, insns[3].opcode)
        // Original body preserved at target index 4.
        assertEquals(Opcode.RETURN_VOID, insns[4].opcode)
        assertTrue(insns.size == 5)
    }

    private fun resolveBranchTarget(instructions: List<Instruction>, branchIndex: Int): Int? {
        val branch = instructions.getOrNull(branchIndex) as? OffsetInstruction ?: return null
        var offset = 0
        val addresses = IntArray(instructions.size)
        instructions.forEachIndexed { index, insn ->
            addresses[index] = offset
            offset += insn.codeUnits
        }
        val targetAddress = addresses[branchIndex] + branch.codeOffset
        return addresses.indexOf(targetAddress).takeIf { it >= 0 }
    }

    private fun validTargetGraph(
        timestampFieldType: String = "Lj$/time/Instant;",
        adapterListType: String = "Ljava/util/List;",
        primaryTimestampReturn: String = "J",
    ): Map<String, ClassDef> = mapOf(
        CLIPBOARD_DATA_HANDLER_CLASS to classDef(
            CLIPBOARD_DATA_HANDLER_CLASS,
            fields = listOf(
                field(CLIPBOARD_DATA_HANDLER_CLASS, "b", "Landroid/content/Context;"),
                field(CLIPBOARD_DATA_HANDLER_CLASS, "e", "Z"),
                field(
                    CLIPBOARD_DATA_HANDLER_CLASS,
                    "f",
                    "Ljava/util/concurrent/atomic/AtomicInteger;",
                ),
            ),
            methods = listOf(
                method(
                    CLIPBOARD_DATA_HANDLER_CLASS,
                    "a",
                    listOf("Landroid/content/Context;"),
                    primaryTimestampReturn,
                    isStatic = true,
                ),
                method(
                    CLIPBOARD_DATA_HANDLER_CLASS,
                    "A",
                    listOf("Landroid/net/Uri;", "I"),
                    "Landroid/database/Cursor;",
                ),
                method(
                    CLIPBOARD_DATA_HANDLER_CLASS,
                    "B",
                    listOf("Landroid/database/Cursor;"),
                    "V",
                ),
                method(CLIPBOARD_DATA_HANDLER_CLASS, "h", emptyList(), "V", registerCount = 2),
            ),
        ),
        CLIPBOARD_LOADER_CALLABLE_CLASS to classDef(
            CLIPBOARD_LOADER_CALLABLE_CLASS,
            fields = listOf(
                field(CLIPBOARD_LOADER_CALLABLE_CLASS, "a", CLIPBOARD_LOADER_OWNER_CLASS),
            ),
            methods = listOf(
                method(
                    CLIPBOARD_LOADER_CALLABLE_CLASS,
                    "call",
                    emptyList(),
                    "Ljava/lang/Object;",
                    registerCount = 2,
                ),
            ),
        ),
        CLIPBOARD_LOADER_OWNER_CLASS to classDef(
            CLIPBOARD_LOADER_OWNER_CLASS,
            fields = listOf(
                field(CLIPBOARD_LOADER_OWNER_CLASS, "b", "Landroid/content/Context;"),
            ),
        ),
        "Ljx;" to classDef(
            "Ljx;",
            methods = listOf(
                method("Ljx;", "n", listOf("I"), "V"),
            ),
        ),
        CLIPBOARD_ADAPTER_CLASS to classDef(
            CLIPBOARD_ADAPTER_CLASS,
            superClass = "Ljx;",
            fields = listOf(
                field(CLIPBOARD_ADAPTER_CLASS, "e", "Landroid/content/Context;"),
                field(CLIPBOARD_ADAPTER_CLASS, "n", adapterListType),
                field(CLIPBOARD_ADAPTER_CLASS, "o", "I"),
            ),
            methods = listOf(
                method(CLIPBOARD_ADAPTER_CLASS, "F", emptyList(), "V", registerCount = 2),
                method(CLIPBOARD_ADAPTER_CLASS, "R", emptyList(), "V"),
            ),
        ),
        CLIPBOARD_ITEM_CLASS to classDef(
            CLIPBOARD_ITEM_CLASS,
            fields = listOf(
                field(CLIPBOARD_ITEM_CLASS, "a", CLIPBOARD_ITEM_CLASS, isStatic = true),
                field(CLIPBOARD_ITEM_CLASS, "b", CLIPBOARD_ITEM_CLASS, isStatic = true),
                field(CLIPBOARD_ITEM_CLASS, "c", CLIPBOARD_ITEM_CLASS, isStatic = true),
                field(CLIPBOARD_ITEM_CLASS, "e", timestampFieldType),
            ),
            methods = listOf(
                method(CLIPBOARD_ITEM_CLASS, "n", emptyList(), "Z"),
                method(CLIPBOARD_ITEM_CLASS, "o", emptyList(), "Z"),
            ),
        ),
        CLIPBOARD_QUERY_UTILS_CLASS to classDef(
            CLIPBOARD_QUERY_UTILS_CLASS,
            methods = listOf(
                method(
                    CLIPBOARD_QUERY_UTILS_CLASS,
                    "d",
                    listOf("Landroid/content/Context;", "I", "J"),
                    "Landroid/net/Uri;",
                    isStatic = true,
                ),
                method(
                    CLIPBOARD_QUERY_UTILS_CLASS,
                    "h",
                    listOf("Landroid/content/Context;", "Ljava/util/List;"),
                    "V",
                    isStatic = true,
                ),
                method(
                    CLIPBOARD_QUERY_UTILS_CLASS,
                    "j",
                    listOf(
                        "Landroid/content/Context;",
                        "Ljava/lang/String;",
                        "[Ljava/lang/String;",
                        "Ljava/lang/String;",
                    ),
                    "Ljava/util/List;",
                    isStatic = true,
                ),
            ),
        ),
    )

    private fun classDef(
        type: String,
        superClass: String = "Ljava/lang/Object;",
        fields: List<ImmutableField> = emptyList(),
        methods: List<ImmutableMethod> = emptyList(),
    ): ClassDef = ImmutableClassDef(
        type,
        AccessFlags.PUBLIC.value,
        superClass,
        null,
        null,
        null,
        fields,
        methods,
    )

    private fun field(
        owner: String,
        name: String,
        type: String,
        isStatic: Boolean = false,
    ): ImmutableField = ImmutableField(
        owner,
        name,
        type,
        AccessFlags.PUBLIC.value or if (isStatic) AccessFlags.STATIC.value else 0,
        null,
        null,
        null,
    )

    private fun method(
        owner: String,
        name: String,
        params: List<String>,
        returnType: String,
        isStatic: Boolean = false,
        registerCount: Int = 2,
    ): ImmutableMethod = ImmutableMethod(
        owner,
        name,
        params.map { ImmutableMethodParameter(it, null, null) },
        returnType,
        AccessFlags.PUBLIC.value or if (isStatic) AccessFlags.STATIC.value else 0,
        null,
        null,
        ImmutableMethodImplementation(
            registerCount,
            listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)),
            null,
            null,
        ),
    )

    private fun mutableMethod(
        owner: String,
        name: String,
        returnType: String,
        registerCount: Int,
    ): MutableMethod = method(owner, name, emptyList(), returnType, registerCount = registerCount).toMutable()
}
