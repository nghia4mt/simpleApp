/*
 * Target structure and clipboard prune/loader/trim flow adapted from:
 * https://github.com/jasonwu1994/Gboard-patches (GPL-3.0)
 * Verified target metadata: Gboard 18.8.3.1022711984-release-arm64-v8a and
 * 18.8.4.1022711984-release-arm64-v8a.
 */
package app.morphe.patches.gboard.clipboard

import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.gboard.misc.extension.sharedExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsWithLabels
import app.morphe.util.numberOfParameterRegisters
import app.morphe.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val CLIPBOARD_RUNTIME_CLASS =
    "Lapp/morphe/extension/gboard/clipboard/ClipboardHistoryRuntime;"
internal const val CLIPBOARD_RUNTIME_SPEC_METHOD = "targetClassNames"
internal const val CLIPBOARD_DATA_HANDLER_CLASS = "Lfsl;"
internal const val CLIPBOARD_LOADER_CALLABLE_CLASS = "Lfrc;"
internal const val CLIPBOARD_LOADER_OWNER_CLASS = "Lfrd;"
internal const val CLIPBOARD_ADAPTER_CLASS = "Lfsc;"
internal const val CLIPBOARD_ITEM_CLASS = "Lfqz;"
internal const val CLIPBOARD_QUERY_UTILS_CLASS = "Lfsg;"

private val RUNTIME_SPEC_REGEX = Regex("^[A-Za-z0-9_.$]+(,[A-Za-z0-9_.$]+){5}$")

internal data class ClipboardTargetMapping(
    val label: String,
    val dataHandlerClass: String,
    val loaderCallableClass: String,
    val loaderOwnerClass: String,
    val adapterClass: String,
    val itemClass: String,
    val queryUtilsClass: String,
) {
    /**
     * Converts the 6 target descriptors in runtime resolution order:
     * `(loaderCallable, loaderOwner, dataHandler, adapter, clipItem, queryUtils)`.
     */
    fun toRuntimeSpec(): String {
        val descriptors = listOf(
            loaderCallableClass,
            loaderOwnerClass,
            dataHandlerClass,
            adapterClass,
            itemClass,
            queryUtilsClass,
        )
        val binaryNames = descriptors.map { descriptor ->
            if (!descriptor.startsWith("L") || !descriptor.endsWith(";") || descriptor.length < 3) {
                throw PatchException(
                    "Clipboard history retention: invalid target class descriptor $descriptor",
                )
            }
            descriptor.substring(1, descriptor.length - 1).replace('/', '.')
        }
        val spec = binaryNames.joinToString(",")
        if (!RUNTIME_SPEC_REGEX.matches(spec)) {
            throw PatchException(
                "Clipboard history retention: invalid runtime target spec $spec",
            )
        }
        return spec
    }
}

internal val CLIPBOARD_TARGETS_18_8_3 = ClipboardTargetMapping(
    label = "18.8.3",
    dataHandlerClass = CLIPBOARD_DATA_HANDLER_CLASS,
    loaderCallableClass = CLIPBOARD_LOADER_CALLABLE_CLASS,
    loaderOwnerClass = CLIPBOARD_LOADER_OWNER_CLASS,
    adapterClass = CLIPBOARD_ADAPTER_CLASS,
    itemClass = CLIPBOARD_ITEM_CLASS,
    queryUtilsClass = CLIPBOARD_QUERY_UTILS_CLASS,
)

internal val CLIPBOARD_TARGETS_18_8_4 = ClipboardTargetMapping(
    label = "18.8.4",
    dataHandlerClass = "Lfsn;",
    loaderCallableClass = "Lfre;",
    loaderOwnerClass = "Lfrf;",
    adapterClass = "Lfse;",
    itemClass = "Lfrb;",
    queryUtilsClass = "Lfsi;",
)

internal val SUPPORTED_CLIPBOARD_TARGET_MAPPINGS = listOf(
    CLIPBOARD_TARGETS_18_8_3,
    CLIPBOARD_TARGETS_18_8_4,
)

private val ALLOWED_TIMESTAMP_FIELD_TYPES = setOf(
    "Lj$/time/Instant;",
    "Ljava/time/Instant;",
    "J",
    "Ljava/lang/Long;",
)

private val ALLOWED_ADAPTER_LIST_TYPES = setOf(
    "Ljava/util/List;",
    "Ljava/util/ArrayList;",
)

private val ALLOWED_PRIMARY_TIMESTAMP_RETURNS = setOf("J", "Ljava/lang/Long;")

/**
 * Fails fast if the APK does not match the exact Gboard clipboard target structure expected by
 * [CLIPBOARD_RUNTIME_CLASS] so incompatible/drifted builds are never silently patched.
 */
internal fun validateClipboardTargets(
    mapping: ClipboardTargetMapping,
    resolveClass: (String) -> ClassDef?,
) {
    fun requireClass(descriptor: String): ClassDef =
        resolveClass(descriptor)
            ?: throw PatchException("Clipboard history retention: missing class $descriptor")

    fun requireField(
        classDef: ClassDef,
        name: String,
        isStatic: Boolean,
        allowedTypes: Set<String>,
    ): Field {
        val field = classDef.fields.firstOrNull { f ->
            f.name == name &&
                AccessFlags.STATIC.isSet(f.accessFlags) == isStatic &&
                f.type in allowedTypes
        }
        return field ?: throw PatchException(
            "Clipboard history retention: missing ${if (isStatic) "static" else "instance"} " +
                "field ${classDef.type}->$name with type in $allowedTypes",
        )
    }

    fun requireMethod(
        classDef: ClassDef,
        name: String,
        isStatic: Boolean,
        parameterTypes: List<String>,
        returnTypePredicate: (String) -> Boolean,
        expectedReturnDescription: String,
    ): Method {
        val method = classDef.methods.firstOrNull { m ->
            m.name == name &&
                AccessFlags.STATIC.isSet(m.accessFlags) == isStatic &&
                m.parameterTypes.map(CharSequence::toString) == parameterTypes &&
                returnTypePredicate(m.returnType)
        }
        return method ?: throw PatchException(
            "Clipboard history retention: missing ${if (isStatic) "static" else "instance"} " +
                "method ${classDef.type}->$name(${parameterTypes.joinToString("")})" +
                expectedReturnDescription,
        )
    }

    fun requireHookableMethod(method: Method) {
        val impl = method.implementation
        if (impl == null || !impl.instructions.iterator().hasNext()) {
            throw PatchException(
                "Clipboard history retention: ${method.definingClass}->${method.name} " +
                    "has no implementation",
            )
        }
        val localCount = impl.registerCount - method.numberOfParameterRegisters
        if (localCount < 1) {
            throw PatchException(
                "Clipboard history retention: ${method.definingClass}->${method.name} " +
                    "needs at least 1 local register, found $localCount",
            )
        }
    }

    val dataHandler = requireClass(mapping.dataHandlerClass)
    requireField(dataHandler, "b", isStatic = false, setOf("Landroid/content/Context;"))
    requireField(dataHandler, "e", isStatic = false, setOf("Z"))
    requireField(dataHandler, "f", isStatic = false, setOf("Ljava/util/concurrent/atomic/AtomicInteger;"))
    requireMethod(
        dataHandler,
        name = "a",
        isStatic = true,
        parameterTypes = listOf("Landroid/content/Context;"),
        returnTypePredicate = { it in ALLOWED_PRIMARY_TIMESTAMP_RETURNS },
        expectedReturnDescription = "J|Ljava/lang/Long;",
    )
    requireMethod(
        dataHandler,
        name = "A",
        isStatic = false,
        parameterTypes = listOf("Landroid/net/Uri;", "I"),
        returnTypePredicate = { it == "Landroid/database/Cursor;" },
        expectedReturnDescription = "Landroid/database/Cursor;",
    )
    requireMethod(
        dataHandler,
        name = "B",
        isStatic = false,
        parameterTypes = listOf("Landroid/database/Cursor;"),
        returnTypePredicate = { true },
        expectedReturnDescription = "*",
    )
    val pruneMethod = requireMethod(
        dataHandler,
        name = "h",
        isStatic = false,
        parameterTypes = emptyList(),
        returnTypePredicate = { it == "V" },
        expectedReturnDescription = "V",
    )
    requireHookableMethod(pruneMethod)

    val loaderCallable = requireClass(mapping.loaderCallableClass)
    requireField(loaderCallable, "a", isStatic = false, setOf(mapping.loaderOwnerClass))
    val loaderMethod = requireMethod(
        loaderCallable,
        name = "call",
        isStatic = false,
        parameterTypes = emptyList(),
        returnTypePredicate = { it == "Ljava/lang/Object;" },
        expectedReturnDescription = "Ljava/lang/Object;",
    )
    requireHookableMethod(loaderMethod)

    val loaderOwner = requireClass(mapping.loaderOwnerClass)
    requireField(loaderOwner, "b", isStatic = false, setOf("Landroid/content/Context;"))

    val adapter = requireClass(mapping.adapterClass)
    requireField(adapter, "e", isStatic = false, setOf("Landroid/content/Context;"))
    requireField(adapter, "n", isStatic = false, ALLOWED_ADAPTER_LIST_TYPES)
    requireField(adapter, "o", isStatic = false, setOf("I"))
    val trimMethod = requireMethod(
        adapter,
        name = "F",
        isStatic = false,
        parameterTypes = emptyList(),
        returnTypePredicate = { it == "V" },
        expectedReturnDescription = "V",
    )
    requireHookableMethod(trimMethod)
    requireMethod(
        adapter,
        name = "R",
        isStatic = false,
        parameterTypes = emptyList(),
        returnTypePredicate = { it == "V" },
        expectedReturnDescription = "V",
    )

    var superType = adapter.superclass
    val visited = mutableSetOf<String>()
    var foundNotifyRemoved = false
    while (superType != null && visited.add(superType)) {
        val superClass = resolveClass(superType) ?: break
        if (superClass.methods.any { m ->
                !AccessFlags.STATIC.isSet(m.accessFlags) &&
                    m.name == "n" &&
                    m.parameterTypes.map(CharSequence::toString) == listOf("I") &&
                    m.returnType == "V"
            }
        ) {
            foundNotifyRemoved = true
            break
        }
        superType = superClass.superclass
    }
    if (!foundNotifyRemoved) {
        throw PatchException(
            "Clipboard history retention: missing instance method n(I)V in superclass " +
                "hierarchy of ${mapping.adapterClass}",
        )
    }

    val clipItem = requireClass(mapping.itemClass)
    requireField(clipItem, "a", isStatic = true, setOf(mapping.itemClass))
    requireField(clipItem, "b", isStatic = true, setOf(mapping.itemClass))
    requireField(clipItem, "c", isStatic = true, setOf(mapping.itemClass))
    requireField(clipItem, "e", isStatic = false, ALLOWED_TIMESTAMP_FIELD_TYPES)
    requireMethod(
        clipItem,
        name = "n",
        isStatic = false,
        parameterTypes = emptyList(),
        returnTypePredicate = { it == "Z" },
        expectedReturnDescription = "Z",
    )
    requireMethod(
        clipItem,
        name = "o",
        isStatic = false,
        parameterTypes = emptyList(),
        returnTypePredicate = { it == "Z" },
        expectedReturnDescription = "Z",
    )

    val queryUtils = requireClass(mapping.queryUtilsClass)
    requireMethod(
        queryUtils,
        name = "d",
        isStatic = true,
        parameterTypes = listOf("Landroid/content/Context;", "I", "J"),
        returnTypePredicate = { it == "Landroid/net/Uri;" },
        expectedReturnDescription = "Landroid/net/Uri;",
    )
    requireMethod(
        queryUtils,
        name = "h",
        isStatic = true,
        parameterTypes = listOf("Landroid/content/Context;", "Ljava/util/List;"),
        returnTypePredicate = { true },
        expectedReturnDescription = "*",
    )
    requireMethod(
        queryUtils,
        name = "j",
        isStatic = true,
        parameterTypes = listOf(
            "Landroid/content/Context;",
            "Ljava/lang/String;",
            "[Ljava/lang/String;",
            "Ljava/lang/String;",
        ),
        returnTypePredicate = { it.startsWith("L") },
        expectedReturnDescription = "L*;",
    )
}

internal fun resolveClipboardTargets(
    mappings: List<ClipboardTargetMapping> = SUPPORTED_CLIPBOARD_TARGET_MAPPINGS,
    resolveClass: (String) -> ClassDef?,
): ClipboardTargetMapping {
    val matched = mutableListOf<ClipboardTargetMapping>()
    val failures = mutableListOf<Pair<ClipboardTargetMapping, String>>()
    for (mapping in mappings) {
        try {
            validateClipboardTargets(mapping, resolveClass)
            matched += mapping
        } catch (ex: PatchException) {
            failures += mapping to (ex.message ?: ex.toString())
        }
    }
    if (matched.size == 1) {
        return matched.single()
    }
    if (matched.size > 1) {
        throw PatchException(
            "Clipboard history retention: ambiguous target mappings matched " +
                "(${matched.joinToString { it.label }})",
        )
    }
    throw PatchException(
        "Clipboard history retention: no supported Gboard target mapping matched " +
            "(${failures.joinToString("; ") { "[${it.first.label}] ${it.second}" }})",
    )
}

internal fun applyClipboardTargetSpec(method: MutableMethod, mapping: ClipboardTargetMapping) {
    if (!AccessFlags.STATIC.isSet(method.accessFlags) ||
        method.parameterTypes.isNotEmpty() ||
        method.returnType != "Ljava/lang/String;"
    ) {
        throw PatchException(
            "Clipboard history retention: unexpected runtime spec method signature " +
                "${method.definingClass}->${method.name}" +
                "(${method.parameterTypes.joinToString("")})${method.returnType}",
        )
    }
    val impl = method.implementation
        ?: throw PatchException(
            "Clipboard history retention: ${method.definingClass}->${method.name} " +
                "has no implementation",
        )
    val instructions = impl.instructions.toList()
    if (instructions.isEmpty()) {
        throw PatchException(
            "Clipboard history retention: ${method.definingClass}->${method.name} " +
                "has empty implementation",
        )
    }
    if (impl.registerCount < 1) {
        throw PatchException(
            "Clipboard history retention: ${method.definingClass}->${method.name} " +
                "needs at least 1 register, found ${impl.registerCount}",
        )
    }
    val first = instructions.first()
    val firstString = if (first.opcode == Opcode.CONST_STRING || first.opcode == Opcode.CONST_STRING_JUMBO) {
        ((first as? ReferenceInstruction)?.reference as? StringReference)?.string
    } else {
        null
    }
    if (!firstString.isNullOrEmpty()) {
        throw PatchException(
            "Clipboard history retention: ${method.definingClass}->${method.name} " +
                "is already configured",
        )
    }
    method.returnEarly(mapping.toRuntimeSpec())
}

private fun MutableMethod.ensureHookPreconditions(
    expectedReturnType: String,
    runtimeMethodName: String,
) {
    if (AccessFlags.STATIC.isSet(accessFlags) ||
        parameterTypes.isNotEmpty() ||
        returnType != expectedReturnType
    ) {
        throw PatchException(
            "Clipboard history retention: unexpected hook target signature " +
                "$definingClass->$name(${parameterTypes.joinToString("")})$returnType",
        )
    }
    val impl = implementation
        ?: throw PatchException(
            "Clipboard history retention: $definingClass->$name has no implementation",
        )
    val instructions = impl.instructions.toList()
    if (instructions.isEmpty()) {
        throw PatchException(
            "Clipboard history retention: $definingClass->$name has empty implementation",
        )
    }
    val localCount = impl.registerCount - numberOfParameterRegisters
    if (localCount < 1) {
        throw PatchException(
            "Clipboard history retention: $definingClass->$name needs at least 1 local register, " +
                "found $localCount",
        )
    }
    val alreadyHooked = instructions.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref?.definingClass == CLIPBOARD_RUNTIME_CLASS && ref.name == runtimeMethodName
    }
    if (alreadyHooked) {
        throw PatchException(
            "Clipboard history retention: $definingClass->$name is already hooked with " +
                runtimeMethodName,
        )
    }
}

internal fun applyClipboardPruneHook(method: MutableMethod) {
    method.ensureHookPreconditions("V", "handleCustomPrune")
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p0 .. p0 }, $CLIPBOARD_RUNTIME_CLASS->handleCustomPrune(Ljava/lang/Object;)Z
            move-result v0
            if-eqz v0, :morphe_clip_prune_stock
            return-void
        """.trimIndent(),
        ExternalLabel("morphe_clip_prune_stock", method.getInstruction(0)),
    )
}

internal fun applyClipboardLoaderHook(method: MutableMethod) {
    method.ensureHookPreconditions("Ljava/lang/Object;", "maybeBuildLoaderResult")
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p0 .. p0 }, $CLIPBOARD_RUNTIME_CLASS->maybeBuildLoaderResult(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v0
            if-eqz v0, :morphe_clip_loader_stock
            return-object v0
        """.trimIndent(),
        ExternalLabel("morphe_clip_loader_stock", method.getInstruction(0)),
    )
}

internal fun applyClipboardTrimHook(method: MutableMethod) {
    method.ensureHookPreconditions("V", "handleCustomTrim")
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p0 .. p0 }, $CLIPBOARD_RUNTIME_CLASS->handleCustomTrim(Ljava/lang/Object;)Z
            move-result v0
            if-eqz v0, :morphe_clip_trim_stock
            return-void
        """.trimIndent(),
        ExternalLabel("morphe_clip_trim_stock", method.getInstruction(0)),
    )
}

@Suppress("unused")
val clipboardHistoryPatch = bytecodePatch(
    name = "Clipboard history retention",
    description = "Disables Gboard's time-based auto-deletion of unpinned clipboard items and " +
        "retains the 10 most recent unpinned items while preserving pinned and special items. " +
        "Target structure adapted from jasonwu1994/Gboard-patches (GPL-3.0).",
) {
    dependsOn(sharedExtensionPatch)
    compatibleWith(*AppCompatibilities.gboard())

    execute {
        val targetMapping = resolveClipboardTargets { classDefByOrNull(it) }

        if (classDefByOrNull(CLIPBOARD_RUNTIME_CLASS) == null) {
            throw PatchException(
                "Clipboard history retention: missing runtime class $CLIPBOARD_RUNTIME_CLASS",
            )
        }
        val runtimeClass = mutableClassDefBy(CLIPBOARD_RUNTIME_CLASS)
        val targetSpecMethod = runtimeClass.methods.firstOrNull {
            AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.name == CLIPBOARD_RUNTIME_SPEC_METHOD &&
                it.parameterTypes.isEmpty() &&
                it.returnType == "Ljava/lang/String;"
        } ?: throw PatchException(
            "Clipboard history retention: missing static method " +
                "$CLIPBOARD_RUNTIME_CLASS->$CLIPBOARD_RUNTIME_SPEC_METHOD()Ljava/lang/String;",
        )

        val pruneClass = mutableClassDefBy(targetMapping.dataHandlerClass)
        val pruneMethod = pruneClass.methods.first {
            !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.name == "h" &&
                it.parameterTypes.isEmpty() &&
                it.returnType == "V"
        }

        val loaderClass = mutableClassDefBy(targetMapping.loaderCallableClass)
        val loaderMethod = loaderClass.methods.first {
            !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.name == "call" &&
                it.parameterTypes.isEmpty() &&
                it.returnType == "Ljava/lang/Object;"
        }

        val adapterClass = mutableClassDefBy(targetMapping.adapterClass)
        val trimMethod = adapterClass.methods.first {
            !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.name == "F" &&
                it.parameterTypes.isEmpty() &&
                it.returnType == "V"
        }

        applyClipboardTargetSpec(targetSpecMethod, targetMapping)
        applyClipboardPruneHook(pruneMethod)
        applyClipboardLoaderHook(loaderMethod)
        applyClipboardTrimHook(trimMethod)
    }
}
