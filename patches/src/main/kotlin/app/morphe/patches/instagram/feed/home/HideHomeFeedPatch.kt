package app.morphe.patches.instagram.feed.home

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_HOOKS_CLASS
import app.morphe.patches.instagram.shared.enableInstagramStatus
import app.morphe.patches.instagram.shared.instagramLog
import app.morphe.patches.instagram.shared.invokeRegisters
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.loadsStringContaining
import app.morphe.patches.instagram.shared.mutableCopy
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.ref
import app.morphe.patches.instagram.shared.requireInstagramStatus
import app.morphe.patches.instagram.shared.stringAt
import app.morphe.patches.instagram.shared.virtualReceiver
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsAtControlFlowLabel
import app.morphe.util.classDefForEachReferencing
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH_NAME = "Hide the home feed"
private const val OBJECT_TYPE = "Ljava/lang/Object;"
private const val CLIPS_NETEGO = "Lcom/instagram/api/schemas/ClipsNetego;"
private const val FEED_MEDIA_CACHE = "Lcom/instagram/mainfeed/network/FeedMediaCache;"
private const val NEW_POSTS_HEADER = "New posts for you"
private const val BUILD_MODELS_LOG = "MainfeedAdapter.buildModels"
private const val SHIMMER_KEY = "shimmer"
private const val SHIMMER_LABEL = "SHIMMER"

private const val FILTER_HOME_FEED_ITEM =
    "$INSTAGRAM_HOOKS_CLASS->filterHomeFeedItem($OBJECT_TYPE)$OBJECT_TYPE"
private const val SAFE_INDEXED_INSERT =
    "$INSTAGRAM_HOOKS_CLASS->safeIndexedInsert(Ljava/util/List;I$OBJECT_TYPE)V"
private const val FEED_HAS_NEXT_PAGE =
    "$INSTAGRAM_HOOKS_CLASS->feedHasNextPage(I)I"

private val LIST_CALL_OPCODES = setOf(
    Opcode.INVOKE_VIRTUAL,
    Opcode.INVOKE_VIRTUAL_RANGE,
    Opcode.INVOKE_INTERFACE,
    Opcode.INVOKE_INTERFACE_RANGE,
)
private val LIST_TYPES = setOf(
    "Ljava/util/AbstractList;",
    "Ljava/util/ArrayList;",
    "Ljava/util/List;",
)
private val OBJECT_MOVES = setOf(
    Opcode.MOVE_OBJECT,
    Opcode.MOVE_OBJECT_FROM16,
    Opcode.MOVE_OBJECT_16,
)

private fun BytecodePatchContext.findUniqueMethod(
    role: String,
    strings: List<String>,
    predicate: (Method) -> Boolean,
): Method {
    val matches = mutableListOf<Method>()
    classDefForEachReferencing(strings = strings) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        cls.methods.filterTo(matches, predicate)
    }
    return matches.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one $role, found ${matches.size}")
}

private fun BytecodePatchContext.findFeedItemTypeAndHelper(): Pair<String, Method> {
    val parser = findUniqueMethod("feed item parser", listOf("media_or_ad")) { method ->
        method.returnType == OBJECT_TYPE &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0].toString().startsWith("L") &&
            method.loadsString("media_or_ad") &&
            method.loadsStringContaining("clips_netego")
    }
    val candidateTypes = parser.readOnlyInstructions()
        .asSequence()
        .filter { it.opcode == Opcode.NEW_INSTANCE }
        .mapNotNull { (it.ref() as? TypeReference)?.type }
        .distinct()
        .filter { type -> classDefByOrNull(type)?.fields?.any { it.type == CLIPS_NETEGO } == true }
        .toList()
    val itemType = candidateTypes.singleOrNull() ?: throw PatchException(
        "$PATCH_NAME: expected one feed item type with $CLIPS_NETEGO field, found $candidateTypes",
    )
    val itemClass = classDefByOrNull(itemType)
        ?: throw PatchException("$PATCH_NAME: missing feed item class $itemType")
    val helpers = itemClass.methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.returnType == itemType &&
            method.parameterTypes.size == 1 &&
            method.readOnlyInstructions().any {
                (it.ref() as? MethodReference)?.name == "parseFromJsonParser"
            }
    }
    val helper = helpers.singleOrNull() ?: throw PatchException(
        "$PATCH_NAME: expected one static parse helper on $itemType, found ${helpers.size}",
    )
    return itemType to helper
}

private fun Method.sameSignatureAs(other: Method): Boolean =
    definingClass == other.definingClass &&
        name == other.name &&
        returnType == other.returnType &&
        parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

private fun Instruction.callsStatic(target: Method): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val called = ref() as? MethodReference ?: return false
    return called.definingClass == target.definingClass &&
        called.name == target.name &&
        called.returnType == target.returnType &&
        called.parameterTypes.map(CharSequence::toString) == target.parameterTypes.map(CharSequence::toString)
}

private fun Instruction.callsDirect(target: Method): Boolean {
    if (opcode != Opcode.INVOKE_DIRECT && opcode != Opcode.INVOKE_DIRECT_RANGE) return false
    val called = ref() as? MethodReference ?: return false
    return called.definingClass == target.definingClass &&
        called.name == target.name &&
        called.returnType == target.returnType &&
        called.parameterTypes.map(CharSequence::toString) == target.parameterTypes.map(CharSequence::toString)
}

private fun parserCallSignature(helper: Method): Pair<String, String>? {
    val own = helper.readOnlyInstructions()
    val parseIndex = own.indexOfFirst { (it.ref() as? MethodReference)?.name == "parseFromJsonParser" }
    val load = own.getOrNull(parseIndex - 1)?.takeIf { it.opcode == Opcode.SGET_OBJECT } ?: return null
    val parserField = load.ref()?.toString() ?: return null
    val parseCall = own[parseIndex].ref()?.toString() ?: return null
    return parserField to parseCall
}

private fun findHomeStoreReader(
    context: BytecodePatchContext,
    itemType: String,
    helper: Method,
): Pair<Method, List<Method>> {
    val cache = context.classDefByOrNull(FEED_MEDIA_CACHE)
        ?: throw PatchException("$PATCH_NAME: missing $FEED_MEDIA_CACHE")
    val createdTypes = cache.methods
        .asSequence()
        .flatMap { it.readOnlyInstructions().asSequence() }
        .filter { it.opcode == Opcode.NEW_INSTANCE }
        .mapNotNull { (it.ref() as? TypeReference)?.type }
        .distinct()
        .toList()

    val parserSig = parserCallSignature(helper)
    val candidates = mutableListOf<Pair<Method, List<Method>>>()
    for (type in createdTypes) {
        val storeClass = context.classDefByOrNull(type) ?: continue
        val storeParses = if (parserSig == null) {
            emptyList()
        } else {
            val (parserField, parseCall) = parserSig
            storeClass.methods.filter { method ->
                val code = method.readOnlyInstructions()
                !AccessFlags.STATIC.isSet(method.accessFlags) &&
                    method.returnType == itemType &&
                    method.parameterTypes.map(CharSequence::toString) == helper.parameterTypes.map(CharSequence::toString) &&
                    code.indices.any { i ->
                        code[i].opcode == Opcode.SGET_OBJECT &&
                            code[i].ref()?.toString() == parserField &&
                            code.getOrNull(i + 1)?.ref()?.toString() == parseCall
                    }
            }
        }
        for (method in storeClass.methods) {
            if (method.returnType != itemType ||
                method.parameterTypes.map(CharSequence::toString) != listOf("[B")
            ) {
                continue
            }
            val code = method.readOnlyInstructions()
            if (code.any { it.callsStatic(helper) || storeParses.any(it::callsDirect) }) {
                candidates += method to storeParses
            }
        }
    }
    return candidates.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one cached feed item reader, found ${candidates.size}")
}

private fun collectItemReadSites(
    reader: Method,
    helper: Method,
    itemType: String,
    storeParses: List<Method> = emptyList(),
): List<Pair<Int, Int>> {
    val code = reader.readOnlyInstructions()
    val where = "${reader.definingClass}->${reader.name}"
    val directSites = code.indices
        .filter { idx -> code[idx].callsStatic(helper) || storeParses.any(code[idx]::callsDirect) }
        .map { idx ->
            val moveResult = code.getOrNull(idx + 1)
                ?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction
                ?: throw PatchException("$PATCH_NAME: $where discards parsed feed item")
            (idx + 2) to moveResult.registerA
        }

    val parserSig = parserCallSignature(helper)
    val inlinedSites = if (parserSig == null) {
        emptyList()
    } else {
        val (parserField, parseCall) = parserSig
        code.indices.filter { idx ->
            val loaded = code[idx]
            val call = code.getOrNull(idx + 1)
            loaded.opcode == Opcode.SGET_OBJECT &&
                loaded.ref()?.toString() == parserField &&
                call?.ref()?.toString() == parseCall &&
                call.virtualReceiver() == (loaded as OneRegisterInstruction).registerA
        }.map { idx ->
            val moved = code.getOrNull(idx + 2)
                ?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction
            val cast = code.getOrNull(idx + 3)
                ?.takeIf { it.opcode == Opcode.CHECK_CAST } as? OneRegisterInstruction
            val castType = (code.getOrNull(idx + 3)?.ref() as? TypeReference)?.type
            if (moved == null || cast == null || cast.registerA != moved.registerA || castType != itemType) {
                throw PatchException("$PATCH_NAME: $where has unexpected inlined feed item parse layout")
            }
            (idx + 4) to moved.registerA
        }
    }

    val sites = (directSites + inlinedSites).sortedBy { it.first }
    if (sites.isEmpty()) {
        throw PatchException("$PATCH_NAME: $where reads no feed item")
    }
    return sites
}

private fun BytecodePatchContext.filterHomeFeedItems() {
    val (itemType, helper) = findFeedItemTypeAndHelper()
    val responseParser = findUniqueMethod("Home feed response parser", listOf("pull_to_refresh_window_ms")) { method ->
        method.returnType == OBJECT_TYPE &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0].toString().startsWith("L") &&
            method.loadsString("pull_to_refresh_window_ms") &&
            method.loadsStringContaining("feed_items")
    }
    val (storeReader, storeParses) = findHomeStoreReader(this, itemType, helper)

    val targets = listOf(
        responseParser to collectItemReadSites(responseParser, helper, itemType),
        storeReader to collectItemReadSites(storeReader, helper, itemType, storeParses),
    )

    for ((reader, sites) in targets) {
        val mutable = reader.mutableCopy(this)
        for ((afterIndex, reg) in sites.asReversed()) {
            mutable.addInstructions(
                afterIndex,
                """
                    invoke-static/range { v$reg .. v$reg }, $FILTER_HOME_FEED_ITEM
                    move-result-object v$reg
                    check-cast v$reg, $itemType
                """.trimIndent(),
            )
        }
    }
}

private fun Instruction.isIndexedListAdd(): Boolean {
    if (opcode !in LIST_CALL_OPCODES) return false
    val called = ref() as? MethodReference ?: return false
    return called.name == "add" &&
        called.returnType == "V" &&
        called.definingClass in LIST_TYPES &&
        called.parameterTypes.map(CharSequence::toString) == listOf("I", OBJECT_TYPE)
}

private fun Instruction.makesHeader(headerCtors: Set<String>): Boolean {
    if (opcode != Opcode.INVOKE_DIRECT && opcode != Opcode.INVOKE_DIRECT_RANGE) return false
    val called = ref() as? MethodReference ?: return false
    return called.name == "<init>" &&
        "${called.definingClass}(${called.parameterTypes.joinToString("")})" in headerCtors
}

private fun BytecodePatchContext.guardNewPostsHeader() {
    val owners = mutableListOf<ClassDef>()
    classDefForEachReferencing(strings = listOf(NEW_POSTS_HEADER)) { cls ->
        if (!cls.type.startsWith(EXTENSION_ROOT)) {
            owners += cls
        }
    }
    val headerCtors = owners.flatMap { owner ->
        owner.methods.filter { it.name == "<init>" && it.loadsString(NEW_POSTS_HEADER) }
    }.mapTo(HashSet()) { "${it.definingClass}(${it.parameterTypes.joinToString("")})" }

    val callers = mutableListOf<ClassDef>()
    if (headerCtors.isNotEmpty()) {
        val ctorTypes = headerCtors.mapTo(HashSet()) { it.substringBefore('(') }
        classDefForEachReferencing(types = ctorTypes, names = listOf("<init>")) { cls ->
            if (!cls.type.startsWith(EXTENSION_ROOT)) {
                callers += cls
            }
        }
    }

    var guarded = 0
    for (cls in (owners + callers).distinctBy { it.type }) {
        for (method in cls.methods) {
            val code = method.readOnlyInstructions()
            if (code.isEmpty()) continue
            val insertSites = code.indices
                .filter { idx -> method.stringAt(idx) == NEW_POSTS_HEADER || code[idx].makesHeader(headerCtors) }
                .mapNotNull { start -> ((start + 1) until code.size).firstOrNull { code[it].isIndexedListAdd() } }
                .distinct()
            if (insertSites.isEmpty()) continue
            val mutable = method.mutableCopy(this)
            for (site in insertSites) {
                val insn = code[site]
                val replacement = if (insn is RegisterRangeInstruction) {
                    "invoke-static/range { v${insn.startRegister} .. v${insn.startRegister + 2} }, $SAFE_INDEXED_INSERT"
                } else {
                    val regs = insn.invokeRegisters()
                    "invoke-static { v${regs[0]}, v${regs[1]}, v${regs[2]} }, $SAFE_INDEXED_INSERT"
                }
                mutable.replaceInstruction(site, replacement)
                guarded++
            }
        }
    }
    if (guarded == 0) {
        instagramLog.info("$PATCH_NAME: New posts header insert site not found; skipping header guard.")
    }
}

private fun String.isShimmerKey(): Boolean = this == SHIMMER_KEY || this == SHIMMER_LABEL

private fun BytecodePatchContext.preventEmptyFeedSpinner() {
    val adapterCandidates = mutableListOf<Pair<ClassDef, Method>>()
    classDefForEachReferencing(strings = listOf(BUILD_MODELS_LOG)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        val hasBuilder = cls.methods.any { it.loadsString(BUILD_MODELS_LOG) }
        val shimmerMethod = cls.methods.singleOrNull { method ->
            method.readOnlyInstructions().any {
                ((it.ref() as? StringReference)?.string)?.isShimmerKey() == true
            }
        }
        if (hasBuilder && shimmerMethod != null) {
            adapterCandidates += cls to shimmerMethod
        }
    }
    val (adapterClass, shimmerMethod) = adapterCandidates.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one Home feed adapter, found ${adapterCandidates.size}")

    val code = shimmerMethod.readOnlyInstructions()
    val shimmerIndex = code.indexOfFirst {
        ((it.ref() as? StringReference)?.string)?.isShimmerKey() == true
    }
    val flagReadIndex = (shimmerIndex - 1 downTo 0).firstOrNull { code[it].opcode == Opcode.IGET_BOOLEAN }
        ?: throw PatchException("$PATCH_NAME: no boolean flag read before shimmer row")
    val flagRead = code[flagReadIndex] as TwoRegisterInstruction
    val ownerReg = flagRead.registerB
    val copiedFrom = (code.getOrNull(flagReadIndex - 1) as? TwoRegisterInstruction)
        ?.takeIf { code[flagReadIndex - 1].opcode in OBJECT_MOVES && it.registerA == ownerReg && it.registerB != flagRead.registerA }
        ?.registerB
    val feedRegs = setOfNotNull(ownerReg.takeIf { it != flagRead.registerA }, copiedFrom)
    val emptyCall = code.getOrNull(flagReadIndex + 2)
    val emptyRef = emptyCall?.ref() as? MethodReference
    if (emptyCall == null ||
        emptyCall.virtualReceiver() !in feedRegs ||
        emptyRef?.returnType != "Z" ||
        emptyRef.parameterTypes.isNotEmpty()
    ) {
        throw PatchException("$PATCH_NAME: expected feed emptiness check after pagination flag read")
    }
    val hasSecondEmptyCheck = (flagReadIndex + 3 until shimmerIndex).any {
        code[it].ref()?.toString() == emptyRef.toString()
    }
    if (!hasSecondEmptyCheck) {
        throw PatchException("$PATCH_NAME: expected second feed emptiness check before shimmer row")
    }

    val targetFlag = code[flagReadIndex].ref() as FieldReference
    var hooked = 0
    for (method in adapterClass.methods) {
        val methodCode = method.readOnlyInstructions()
        val readIndices = methodCode.indices.filter {
            methodCode[it].opcode == Opcode.IGET_BOOLEAN &&
                methodCode[it].ref()?.toString() == targetFlag.toString()
        }
        if (readIndices.isEmpty()) continue
        val mutable = method.mutableCopy(this)
        for (at in readIndices.asReversed()) {
            val reg = (methodCode[at] as TwoRegisterInstruction).registerA
            mutable.addInstructions(
                at + 1,
                """
                    invoke-static/range { v$reg .. v$reg }, $FEED_HAS_NEXT_PAGE
                    move-result v$reg
                """.trimIndent(),
            )
            hooked++
        }
    }
    if (hooked == 0) {
        throw PatchException("$PATCH_NAME: ${adapterClass.type} never reads ${targetFlag.name}")
    }
}

@Suppress("unused")
val hideHomeFeedPatch = patch(
    name = PATCH_NAME,
    description = "Hides all posts on the Home feed cleanly while keeping the stories tray, " +
        "Explore, Reels, and profile feeds working.",
    default = true,
) {
    dependsOn(instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    executeBytecode {
        requireInstagramStatus("hideHomeFeed")
        filterHomeFeedItems()
        guardNewPostsHeader()
        preventEmptyFeedSpinner()
        enableInstagramStatus("hideHomeFeed")
    }
}
