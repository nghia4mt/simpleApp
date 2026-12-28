package app.morphe.patches.instagram.feed.home

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.feed.shared.collectItemReadSites
import app.morphe.patches.instagram.feed.shared.findFeedItemTypeAndHelper
import app.morphe.patches.instagram.feed.shared.findHomeFeedResponseParser
import app.morphe.patches.instagram.feed.shared.findHomeStoreReader
import app.morphe.patches.instagram.feed.shared.findUniqueFeedMethod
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

private fun Method.sameSignatureAs(other: Method): Boolean =
    definingClass == other.definingClass &&
        name == other.name &&
        returnType == other.returnType &&
        parameterTypes.map(CharSequence::toString) == other.parameterTypes.map(CharSequence::toString)

private fun BytecodePatchContext.filterHomeFeedItems() {
    val (itemType, helper) = findFeedItemTypeAndHelper(PATCH_NAME)
    val responseParser = findHomeFeedResponseParser(PATCH_NAME)
    val (storeReader, storeParses) = findHomeStoreReader(this, PATCH_NAME, itemType, helper)

    val targets = listOf(
        responseParser to collectItemReadSites(PATCH_NAME, responseParser, helper, itemType),
        storeReader to collectItemReadSites(PATCH_NAME, storeReader, helper, itemType, storeParses),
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
