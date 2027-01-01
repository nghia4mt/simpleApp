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
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardHistoryPatchTest {

    @Test
    fun `resolveClipboardTargets matches 18_8_3 graph and alternate instant or list types`() {
        val defaultGraph = validTargetGraph(CLIPBOARD_TARGETS_18_8_3)
        assertEquals(CLIPBOARD_TARGETS_18_8_3, resolveClipboardTargets { defaultGraph[it] })

        val altGraph = validTargetGraph(
            mapping = CLIPBOARD_TARGETS_18_8_3,
            timestampFieldType = "J",
            adapterListType = "Ljava/util/ArrayList;",
            primaryTimestampReturn = "Ljava/lang/Long;",
        )
        assertEquals(CLIPBOARD_TARGETS_18_8_3, resolveClipboardTargets { altGraph[it] })
    }

    @Test
    fun `resolveClipboardTargets matches 18_8_4 graph even with decoy fsl class`() {
        val graph1884 = validTargetGraph(CLIPBOARD_TARGETS_18_8_4) + mapOf(
            // Real 18.8.4 layout: Lfsl; is an unrelated inner class holding Lfsn; a.
            CLIPBOARD_DATA_HANDLER_CLASS to classDef(
                CLIPBOARD_DATA_HANDLER_CLASS,
                fields = listOf(field(CLIPBOARD_DATA_HANDLER_CLASS, "a", "Lfsn;")),
            ),
        )
        assertEquals(CLIPBOARD_TARGETS_18_8_4, resolveClipboardTargets { graph1884[it] })
        assertEquals("fre,frf,fsn,fse,frb,fsi", CLIPBOARD_TARGETS_18_8_4.toRuntimeSpec())
        assertEquals("frc,frd,fsl,fsc,fqz,fsg", CLIPBOARD_TARGETS_18_8_3.toRuntimeSpec())
    }

    @Test
    fun `resolveClipboardTargets rejects ambiguous graphs when both mappings match`() {
        val combined = validTargetGraph(CLIPBOARD_TARGETS_18_8_3) +
            validTargetGraph(CLIPBOARD_TARGETS_18_8_4)
        val ex = assertThrows(PatchException::class.java) {
            resolveClipboardTargets { combined[it] }
        }
        assertTrue(ex.message.orEmpty().contains("ambiguous"))
    }

    @Test
    fun `resolveClipboardTargets fails fast when neither mapping matches`() {
        listOf(CLIPBOARD_TARGETS_18_8_3, CLIPBOARD_TARGETS_18_8_4).forEach { mapping ->
            val base = validTargetGraph(mapping)

            // Missing class.
            assertThrows(PatchException::class.java) {
                resolveClipboardTargets { if (it == mapping.dataHandlerClass) null else base[it] }
            }

            // Wrong field type on clipItem.e.
            val badTimestamp = base.toMutableMap().apply {
                put(
                    mapping.itemClass,
                    classDef(
                        mapping.itemClass,
                        fields = listOf(
                            field(mapping.itemClass, "a", mapping.itemClass, isStatic = true),
                            field(mapping.itemClass, "b", mapping.itemClass, isStatic = true),
                            field(mapping.itemClass, "c", mapping.itemClass, isStatic = true),
                            field(mapping.itemClass, "e", "Ljava/lang/String;"),
                        ),
                        methods = listOf(
                            method(mapping.itemClass, "n", emptyList(), "Z"),
                            method(mapping.itemClass, "o", emptyList(), "Z"),
                        ),
                    ),
                )
            }
            assertThrows(PatchException::class.java) {
                resolveClipboardTargets { badTimestamp[it] }
            }

            // Wrong method signature on queryUtils.d.
            val badQueryUtils = base.toMutableMap().apply {
                put(
                    mapping.queryUtilsClass,
                    classDef(
                        mapping.queryUtilsClass,
                        methods = listOf(
                            method(
                                mapping.queryUtilsClass,
                                "d",
                                listOf("Landroid/content/Context;", "I"),
                                "Landroid/net/Uri;",
                                isStatic = true,
                            ),
                            method(
                                mapping.queryUtilsClass,
                                "h",
                                listOf("Landroid/content/Context;", "Ljava/util/List;"),
                                "V",
                                isStatic = true,
                            ),
                            method(
                                mapping.queryUtilsClass,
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
                resolveClipboardTargets { badQueryUtils[it] }
            }

            // Missing n(I)V in adapter superclass chain.
            val missingSuperNotify = base.toMutableMap().apply {
                put("Ljx;", classDef("Ljx;", superClass = "Ljava/lang/Object;"))
            }
            assertThrows(PatchException::class.java) {
                resolveClipboardTargets { missingSuperNotify[it] }
            }

            // Hook target with zero local registers.
            val noLocalsPrune = base.toMutableMap().apply {
                put(
                    mapping.dataHandlerClass,
                    classDef(
                        mapping.dataHandlerClass,
                        fields = listOf(
                            field(mapping.dataHandlerClass, "b", "Landroid/content/Context;"),
                            field(mapping.dataHandlerClass, "e", "Z"),
                            field(
                                mapping.dataHandlerClass,
                                "f",
                                "Ljava/util/concurrent/atomic/AtomicInteger;",
                            ),
                        ),
                        methods = listOf(
                            method(
                                mapping.dataHandlerClass,
                                "a",
                                listOf("Landroid/content/Context;"),
                                "J",
                                isStatic = true,
                            ),
                            method(
                                mapping.dataHandlerClass,
                                "A",
                                listOf("Landroid/net/Uri;", "I"),
                                "Landroid/database/Cursor;",
                            ),
                            method(
                                mapping.dataHandlerClass,
                                "B",
                                listOf("Landroid/database/Cursor;"),
                                "V",
                            ),
                            method(mapping.dataHandlerClass, "h", emptyList(), "V", registerCount = 1),
                        ),
                    ),
                )
            }
            assertThrows(PatchException::class.java) {
                resolveClipboardTargets { noLocalsPrune[it] }
            }
        }
    }

    @Test
    fun `applyClipboardTargetSpec rewrites runtime spec method and rejects invalid targets`() {
        listOf(
            CLIPBOARD_TARGETS_18_8_3 to "frc,frd,fsl,fsc,fqz,fsg",
            CLIPBOARD_TARGETS_18_8_4 to "fre,frf,fsn,fse,frb,fsi",
        ).forEach { (mapping, expectedSpec) ->
            val specMethod = mutableSpecMethod()
            applyClipboardTargetSpec(specMethod, mapping)
            val insns = specMethod.implementation!!.instructions.toList()
            assertEquals(Opcode.CONST_STRING, insns[0].opcode)
            assertEquals(
                expectedSpec,
                ((insns[0] as ReferenceInstruction).reference as StringReference).string,
            )
            assertEquals(Opcode.RETURN_OBJECT, insns[1].opcode)
            assertThrows(PatchException::class.java) {
                applyClipboardTargetSpec(specMethod, mapping)
            }
        }

        // Non-static rejected.
        val instanceSpec = mutableSpecMethod(isStatic = false)
        assertThrows(PatchException::class.java) {
            applyClipboardTargetSpec(instanceSpec, CLIPBOARD_TARGETS_18_8_4)
        }

        // Wrong return type rejected.
        val wrongReturn = mutableSpecMethod(returnType = "V")
        assertThrows(PatchException::class.java) {
            applyClipboardTargetSpec(wrongReturn, CLIPBOARD_TARGETS_18_8_4)
        }

        // Zero registers rejected.
        val noRegs = mutableSpecMethod(registerCount = 0)
        assertThrows(PatchException::class.java) {
            applyClipboardTargetSpec(noRegs, CLIPBOARD_TARGETS_18_8_4)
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
        mapping: ClipboardTargetMapping = CLIPBOARD_TARGETS_18_8_3,
        timestampFieldType: String = "Lj$/time/Instant;",
        adapterListType: String = "Ljava/util/List;",
        primaryTimestampReturn: String = "J",
    ): Map<String, ClassDef> = mapOf(
        mapping.dataHandlerClass to classDef(
            mapping.dataHandlerClass,
            fields = listOf(
                field(mapping.dataHandlerClass, "b", "Landroid/content/Context;"),
                field(mapping.dataHandlerClass, "e", "Z"),
                field(
                    mapping.dataHandlerClass,
                    "f",
                    "Ljava/util/concurrent/atomic/AtomicInteger;",
                ),
            ),
            methods = listOf(
                method(
                    mapping.dataHandlerClass,
                    "a",
                    listOf("Landroid/content/Context;"),
                    primaryTimestampReturn,
                    isStatic = true,
                ),
                method(
                    mapping.dataHandlerClass,
                    "A",
                    listOf("Landroid/net/Uri;", "I"),
                    "Landroid/database/Cursor;",
                ),
                method(
                    mapping.dataHandlerClass,
                    "B",
                    listOf("Landroid/database/Cursor;"),
                    "V",
                ),
                method(mapping.dataHandlerClass, "h", emptyList(), "V", registerCount = 2),
            ),
        ),
        mapping.loaderCallableClass to classDef(
            mapping.loaderCallableClass,
            fields = listOf(
                field(mapping.loaderCallableClass, "a", mapping.loaderOwnerClass),
            ),
            methods = listOf(
                method(
                    mapping.loaderCallableClass,
                    "call",
                    emptyList(),
                    "Ljava/lang/Object;",
                    registerCount = 2,
                ),
            ),
        ),
        mapping.loaderOwnerClass to classDef(
            mapping.loaderOwnerClass,
            fields = listOf(
                field(mapping.loaderOwnerClass, "b", "Landroid/content/Context;"),
            ),
        ),
        "Ljx;" to classDef(
            "Ljx;",
            methods = listOf(
                method("Ljx;", "n", listOf("I"), "V"),
            ),
        ),
        mapping.adapterClass to classDef(
            mapping.adapterClass,
            superClass = "Ljx;",
            fields = listOf(
                field(mapping.adapterClass, "e", "Landroid/content/Context;"),
                field(mapping.adapterClass, "n", adapterListType),
                field(mapping.adapterClass, "o", "I"),
            ),
            methods = listOf(
                method(mapping.adapterClass, "F", emptyList(), "V", registerCount = 2),
                method(mapping.adapterClass, "R", emptyList(), "V"),
            ),
        ),
        mapping.itemClass to classDef(
            mapping.itemClass,
            fields = listOf(
                field(mapping.itemClass, "a", mapping.itemClass, isStatic = true),
                field(mapping.itemClass, "b", mapping.itemClass, isStatic = true),
                field(mapping.itemClass, "c", mapping.itemClass, isStatic = true),
                field(mapping.itemClass, "e", timestampFieldType),
            ),
            methods = listOf(
                method(mapping.itemClass, "n", emptyList(), "Z"),
                method(mapping.itemClass, "o", emptyList(), "Z"),
            ),
        ),
        mapping.queryUtilsClass to classDef(
            mapping.queryUtilsClass,
            methods = listOf(
                method(
                    mapping.queryUtilsClass,
                    "d",
                    listOf("Landroid/content/Context;", "I", "J"),
                    "Landroid/net/Uri;",
                    isStatic = true,
                ),
                method(
                    mapping.queryUtilsClass,
                    "h",
                    listOf("Landroid/content/Context;", "Ljava/util/List;"),
                    "V",
                    isStatic = true,
                ),
                method(
                    mapping.queryUtilsClass,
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

    private fun mutableSpecMethod(
        isStatic: Boolean = true,
        returnType: String = "Ljava/lang/String;",
        registerCount: Int = 1,
    ): MutableMethod {
        val instructions = if (registerCount > 0) {
            listOf(
                ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("")),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
            )
        } else {
            listOf(ImmutableInstruction10x(Opcode.RETURN_VOID))
        }
        return ImmutableMethod(
            CLIPBOARD_RUNTIME_CLASS,
            CLIPBOARD_RUNTIME_SPEC_METHOD,
            emptyList(),
            returnType,
            AccessFlags.STATIC.value.takeIf { isStatic } ?: AccessFlags.PUBLIC.value,
            null,
            null,
            ImmutableMethodImplementation(registerCount, instructions, null, null),
        ).toMutable()
    }
}
