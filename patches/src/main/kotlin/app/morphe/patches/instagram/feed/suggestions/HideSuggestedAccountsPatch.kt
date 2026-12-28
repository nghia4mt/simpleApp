package app.morphe.patches.instagram.feed.suggestions

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.feed.shared.collectItemReadSites
import app.morphe.patches.instagram.feed.shared.findFeedItemTypeAndHelper
import app.morphe.patches.instagram.feed.shared.findHomeFeedResponseParser
import app.morphe.patches.instagram.feed.shared.findHomeStoreReader
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_EXTENSION_PACKAGE
import app.morphe.patches.instagram.shared.INSTAGRAM_HOOKS_CLASS
import app.morphe.patches.instagram.shared.enableInstagramStatus
import app.morphe.patches.instagram.shared.instagramLog
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.mutableCopy
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.ref
import app.morphe.patches.instagram.shared.requireInstagramStatus
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.classDefForEachReferencing
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH_NAME = "Hide suggested accounts"
private const val OBJECT_TYPE = "Ljava/lang/Object;"
private const val SUGGESTED_FILTER_CLASS =
    "$INSTAGRAM_EXTENSION_PACKAGE/feed/SuggestedAccountsFilter;"
private const val FILTER_SUGGESTED_FEED_ITEM =
    "$INSTAGRAM_HOOKS_CLASS->filterSuggestedFeedItem($OBJECT_TYPE)$OBJECT_TYPE"
private const val FILTER_SUGGESTED_USERS_UNIT =
    "$INSTAGRAM_HOOKS_CLASS->filterSuggestedUsersUnit($OBJECT_TYPE)$OBJECT_TYPE"

private const val SUGGESTED_USERS_JSON_KEY = "suggested_users"
private const val SUGGESTED_USERS_ENUM_NAME = "SUGGESTED_USERS"

private fun BytecodePatchContext.findFeedItemTypeGetter(itemType: String): Method {
    val itemClass = classDefByOrNull(itemType)
        ?: throw PatchException("$PATCH_NAME: missing feed item class $itemType")

    val enumCandidates = mutableListOf<String>()
    classDefForEachReferencing(strings = listOf(SUGGESTED_USERS_ENUM_NAME, SUGGESTED_USERS_JSON_KEY)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        if (!AccessFlags.ENUM.isSet(cls.accessFlags)) return@classDefForEachReferencing
        if (cls.methods.any {
                it.name == "<clinit>" &&
                    it.loadsString(SUGGESTED_USERS_ENUM_NAME) &&
                    it.loadsString(SUGGESTED_USERS_JSON_KEY)
            }
        ) {
            enumCandidates += cls.type
        }
    }

    val getterCandidates = itemClass.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.parameterTypes.isEmpty() &&
            method.returnType in enumCandidates
    }
    return getterCandidates.singleOrNull() ?: throw PatchException(
        "$PATCH_NAME: expected one FeedItemType getter on $itemType, found ${getterCandidates.size}",
    )
}

private fun BytecodePatchContext.wireFeedItemTypeReader(
    itemType: String,
    typeGetter: Method,
) {
    val filterClass = classDefByOrNull(SUGGESTED_FILTER_CLASS)
        ?: throw PatchException("$PATCH_NAME: missing extension class $SUGGESTED_FILTER_CLASS")
    val stub = filterClass.methods.firstOrNull {
        it.name == "readFeedItemType" &&
            it.parameterTypes.map(CharSequence::toString) == listOf(OBJECT_TYPE) &&
            it.returnType == "Ljava/lang/Enum;"
    } ?: throw PatchException("$PATCH_NAME: missing $SUGGESTED_FILTER_CLASS->readFeedItemType")

    val mutable = stub.mutableCopy(this)
    val impl = mutable.implementation
        ?: throw PatchException("$PATCH_NAME: readFeedItemType has no implementation")
    while (impl.instructions.isNotEmpty()) {
        mutable.removeInstruction(0)
    }
    val itemReg = impl.registerCount - 1
    if (itemReg < 1) {
        throw PatchException("$PATCH_NAME: readFeedItemType requires a dedicated scratch register")
    }
    mutable.addInstructionsWithGuard(
        itemType = itemType,
        getter = typeGetter,
        itemReg = itemReg,
    )
}

private fun app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.addInstructionsWithGuard(
    itemType: String,
    getter: Method,
    itemReg: Int,
) {
    addInstructions(
        0,
        """
            instance-of v0, v$itemReg, $itemType
            if-eqz v0, :not_feed_item
            check-cast v$itemReg, $itemType
            invoke-virtual { v$itemReg }, ${getter.definingClass}->${getter.name}()${getter.returnType}
            move-result-object v0
            return-object v0
            :not_feed_item
            const/4 v0, 0x0
            return-object v0
        """.trimIndent(),
    )
}

private fun findTopLevelSuggestedUsersSite(responseParser: Method): Pair<Int, Pair<Int, String>>? {
    val code = responseParser.readOnlyInstructions()
    val suStringIndex = code.indexOfFirst { insn ->
        (insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) &&
            (insn.ref() as? StringReference)?.string == SUGGESTED_USERS_JSON_KEY
    }
    if (suStringIndex < 0) return null

    val limit = minOf(suStringIndex + 25, code.size - 2)
    for (i in (suStringIndex + 1) until limit) {
        val insn = code[i]
        if (insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) {
            break
        }
        if (insn.opcode != Opcode.MOVE_RESULT_OBJECT) continue
        val moveReg = (insn as OneRegisterInstruction).registerA
        val next = code.getOrNull(i + 1) ?: continue
        if (next.opcode != Opcode.CHECK_CAST) continue
        val castInsn = next as OneRegisterInstruction
        val castType = (next.ref() as? TypeReference)?.type ?: continue
        if (castInsn.registerA != moveReg || castType.startsWith("Ljava/")) continue

        // Confirm this parsed object is written directly onto a FeedResponse field within the branch.
        val writesField = (i + 2 until minOf(i + 6, code.size)).any { j ->
            val candidate = code[j]
            candidate.opcode == Opcode.IPUT_OBJECT &&
                (candidate as TwoRegisterInstruction).registerA == moveReg &&
                (candidate.ref() as? FieldReference)?.type == castType
        }
        if (writesField) {
            return (i + 2) to (moveReg to castType)
        }
    }
    return null
}

@Suppress("unused")
val hideSuggestedAccountsPatch = patch(
    name = PATCH_NAME,
    description = "Hides the \"Accounts to follow\" / \"Suggested for you\" recommendation modules from the home feed.",
    default = false,
) {
    compatibleWith(*AppCompatibilities.instagram())
    dependsOn(instagramExtensionPatch)

    executeBytecode {
        requireInstagramStatus("hideSuggestedAccounts")

        val (itemType, helper) = findFeedItemTypeAndHelper(PATCH_NAME)
        val typeGetter = findFeedItemTypeGetter(itemType)
        wireFeedItemTypeReader(itemType, typeGetter)

        val responseParser = findHomeFeedResponseParser(PATCH_NAME)
        val (storeReader, storeParses) = findHomeStoreReader(this, PATCH_NAME, itemType, helper)

        val responseMutable = responseParser.mutableCopy(this)
        val responseSites = collectItemReadSites(PATCH_NAME, responseParser, helper, itemType)
        val topLevelSite = findTopLevelSuggestedUsersSite(responseParser)
            ?: throw PatchException("$PATCH_NAME: could not locate top-level suggested_users field in feed response")

        // Apply all insertions on responseParser in descending index order so offsets stay valid.
        val responseEdits = mutableListOf<Pair<Int, String>>()
        for ((afterIndex, reg) in responseSites) {
            responseEdits += afterIndex to """
                invoke-static/range { v$reg .. v$reg }, $FILTER_SUGGESTED_FEED_ITEM
                move-result-object v$reg
                check-cast v$reg, $itemType
            """.trimIndent()
        }
        val (topIndex, topRegAndType) = topLevelSite
        val (topReg, topType) = topRegAndType
        responseEdits += topIndex to """
            invoke-static/range { v$topReg .. v$topReg }, $FILTER_SUGGESTED_USERS_UNIT
            move-result-object v$topReg
            check-cast v$topReg, $topType
        """.trimIndent()

        for ((index, smali) in responseEdits.sortedByDescending { it.first }) {
            responseMutable.addInstructions(index, smali)
        }

        val storeMutable = storeReader.mutableCopy(this)
        for ((afterIndex, reg) in collectItemReadSites(PATCH_NAME, storeReader, helper, itemType, storeParses).asReversed()) {
            storeMutable.addInstructions(
                afterIndex,
                """
                    invoke-static/range { v$reg .. v$reg }, $FILTER_SUGGESTED_FEED_ITEM
                    move-result-object v$reg
                    check-cast v$reg, $itemType
                """.trimIndent(),
            )
        }

        enableInstagramStatus("hideSuggestedAccounts")
        instagramLog.info(
            "[$PATCH_NAME] hooked ${responseSites.size} response feed-item reads + top-level suggested_users and cache reader",
        )
    }
}
