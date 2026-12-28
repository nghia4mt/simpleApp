package app.morphe.patches.instagram.feed.shared

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.loadsStringContaining
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.ref
import app.morphe.patches.instagram.shared.virtualReceiver
import app.morphe.util.classDefForEachReferencing
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

internal const val FEED_OBJECT_TYPE = "Ljava/lang/Object;"
private const val CLIPS_NETEGO = "Lcom/instagram/api/schemas/ClipsNetego;"
private const val FEED_MEDIA_CACHE = "Lcom/instagram/mainfeed/network/FeedMediaCache;"

internal fun BytecodePatchContext.findUniqueFeedMethod(
    patchName: String,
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
        ?: throw PatchException("$patchName: expected one $role, found ${matches.size}")
}

internal fun BytecodePatchContext.findFeedItemTypeAndHelper(
    patchName: String,
): Pair<String, Method> {
    val parser = findUniqueFeedMethod(patchName, "feed item parser", listOf("media_or_ad")) { method ->
        method.returnType == FEED_OBJECT_TYPE &&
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
        "$patchName: expected one feed item type with $CLIPS_NETEGO field, found $candidateTypes",
    )
    val itemClass = classDefByOrNull(itemType)
        ?: throw PatchException("$patchName: missing feed item class $itemType")
    val helpers = itemClass.methods.filter { method ->
        AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.returnType == itemType &&
            method.parameterTypes.size == 1 &&
            method.readOnlyInstructions().any {
                (it.ref() as? MethodReference)?.name == "parseFromJsonParser"
            }
    }
    val helper = helpers.singleOrNull() ?: throw PatchException(
        "$patchName: expected one static parse helper on $itemType, found ${helpers.size}",
    )
    return itemType to helper
}

internal fun BytecodePatchContext.findHomeFeedResponseParser(patchName: String): Method =
    findUniqueFeedMethod(patchName, "Home feed response parser", listOf("pull_to_refresh_window_ms")) { method ->
        method.returnType == FEED_OBJECT_TYPE &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0].toString().startsWith("L") &&
            method.loadsString("pull_to_refresh_window_ms") &&
            method.loadsStringContaining("feed_items")
    }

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

internal fun findHomeStoreReader(
    context: BytecodePatchContext,
    patchName: String,
    itemType: String,
    helper: Method,
): Pair<Method, List<Method>> {
    val cache = context.classDefByOrNull(FEED_MEDIA_CACHE)
        ?: throw PatchException("$patchName: missing $FEED_MEDIA_CACHE")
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
        ?: throw PatchException("$patchName: expected one cached feed item reader, found ${candidates.size}")
}

internal fun collectItemReadSites(
    patchName: String,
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
                ?: throw PatchException("$patchName: $where discards parsed feed item")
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
                throw PatchException("$patchName: $where has unexpected inlined feed item parse layout")
            }
            (idx + 4) to moved.registerA
        }
    }

    val sites = (directSites + inlinedSites).sortedBy { it.first }
    if (sites.isEmpty()) {
        throw PatchException("$patchName: $where reads no feed item")
    }
    return sites
}
