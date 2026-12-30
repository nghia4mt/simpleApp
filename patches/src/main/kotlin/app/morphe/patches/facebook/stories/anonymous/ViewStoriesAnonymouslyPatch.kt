/*
 * Forked from:
 * https://github.com/andrewliang25/morphe-patches/blob/main/patches/src/main/kotlin/app/andrewliang/patches/facebook/anonymousstoryviews/AnonymousStoryViewsPatch.kt
 * Copyright 2026 Andrew Liang (GPL-3.0).
 *
 * Modified for simpleApp (Facebook), 2026: declared against 590.1.0.55.111 /
 * 589.0.0.103.55 instead of upstream's 577.0.0.50.72, wired into simpleApp's
 * [app.morphe.patches.facebook.misc.extension.enableStatus] / Settings /
 * settings dialog instead of upstream's "Andrew's Patch Setting", and trimmed
 * to the three hooks below. Hushfacebook's own 589/590 "View stories
 * anonymously" does far more (local watched-state publishing, start-card
 * picking, a "Mark as seen" button); this minimal port keeps only upstream
 * Andrew Liang's sender block, seen-helper hook and seen-field reads.
 */
package app.morphe.patches.facebook.stories.anonymous

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.removeInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.facebook.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.facebook.misc.extension.enableStatus
import app.morphe.patches.facebook.misc.extension.facebookExtensionPatch
import app.morphe.patches.facebook.misc.extension.parameterRegister
import app.morphe.patches.facebook.misc.extension.patchLog
import app.morphe.patches.facebook.misc.extension.requireLocals
import app.morphe.patches.facebook.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** The extension class that keeps the seen state on this device. */
private const val EXTENSION_CLASS = "$EXTENSION_PACKAGE/stories/AnonymousStories;"

/** True while the switch is on: the sender returns without reporting the viewed stories. */
private const val BLOCK_REPORT = "$EXTENSION_CLASS->blockSeenReport()Z"

/** Records one shown card (and its bucket, when complete) as seen on this device. */
private const val MARK_SEEN = "$EXTENSION_CLASS->markCardSeen(Ljava/lang/Object;Ljava/lang/Object;)V"

/** Answers a seen-field read: the server's value, or true for a card/bucket kept on this device. */
private const val IS_SEEN = "$EXTENSION_CLASS->isSeen(Ljava/lang/Object;I)Z"

private const val TREE = "Lcom/facebook/graphservice/tree/TreeJNI;"

/**
 * View stories without being marked as seen (un-seen story viewing).
 *
 * The story viewer collects the cards that you saw and sends them in one request when it pauses
 * or closes; that request (DirectSeenMutation) is the only GraphQL call that viewing a story
 * makes. Facebook also marks a story as seen on the device only when the server answers that
 * request, so the patch does three things (adapted from Andrew Liang's patch):
 *
 * 1. The sender returns at once while the switch is on. It returns void, so nothing reads a result.
 * 2. The seen helper of the viewer tells the extension about each card that it shows.
 * 3. Each read of a seen field (`is_seen_by_viewer` / `is_bucket_seen_by_viewer`) goes through
 *    the extension, which also returns true for the cards and buckets it keeps.
 *
 * Stories you saw still show as seen on this device; replies and reactions still show you.
 */
@Suppress("unused")
val viewStoriesAnonymouslyPatch = patch(
    name = "View stories anonymously",
    description = "Stops Facebook telling the server which stories you saw, so you are not in " +
        "the viewer list (un-seen story viewing). Stories that you saw still show as seen on " +
        "this device. Enabled by default; turn it off in simpleApp Facebook settings.",
    default = true,
) {
    category("Privacy")
    compatibleWith(*AppCompatibilities.facebook())
    dependsOn(settingsPatch, facebookExtensionPatch)

    executeBytecode {
        // 1. The sender is the only void method of the request's class that calls getRequest.
        val getRequest = StorySeenRequestFingerprint.method
        val requestClass = mutableClassDefBy(getRequest.definingClass)
        val senders = requestClass.methods.filter { method ->
            method.returnType == "V" &&
                method.implementation?.instructions?.any { instruction ->
                    val reference =
                        (instruction as? ReferenceInstruction)?.reference as? MethodReference
                    reference?.name == getRequest.name &&
                        reference.definingClass == getRequest.definingClass
                } == true
        }
        if (senders.size != 1) {
            throw PatchException("View stories anonymously: expected 1 story seen sender, found ${senders.size}")
        }
        val sender = senders.single()
        val canFilterViews = hasSendShape(sender)
        if (canFilterViews) {
            sender.filterViews()
        } else {
            // Fallback: Index 0: no local holds anything yet, so v0 is free to take the switch's answer.
            sender.requireLocals("View stories anonymously", 1)
            sender.addInstructionsWithLabels(
                0,
                """
                    invoke-static { }, $BLOCK_REPORT
                    move-result v0
                    if-eqz v0, :original
                    return-void
                """,
                ExternalLabel("original", sender.getInstruction(0)),
            )
        }

        // 2. The seen helper runs once for each card that the viewer shows. It takes the bucket and
        //    the card next to each other, so one range call passes both to the extension. The
        //    parameter registers are intact at index 0.
        val helper = SeenHelperFingerprint.method
        val types = helper.parameterTypes.map { it.toString() }
        val bucketIndex = types.indexOf(STORY_BUCKET)
        if (bucketIndex < 0 || types.getOrNull(bucketIndex + 1) != STORY_CARD) {
            throw PatchException(
                "View stories anonymously: expected a StoryBucket and then a StoryCard parameter " +
                    "on the seen helper, found $types",
            )
        }
        val first = helper.parameterRegister(bucketIndex).removePrefix("p").toInt()
        val mutableHelper = mutableClassDefBy(helper.definingClass).methods.single {
            it.name == helper.name && it.returnType == helper.returnType &&
                it.parameterTypes.map(Any::toString) == helper.parameterTypes.map(Any::toString)
        }
        mutableHelper.addInstructions(
            0,
            "invoke-static/range { p$first .. p${first + 1} }, $MARK_SEEN",
        )

        // 3. Replace seen-field reads with a static call over the same registers. Facebook can
        //    encode the virtual call as either 35c or 3rc; the matching static form is the same size.
        var replaced = 0
        val cardSeenGetters = mutableSetOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith(EXTENSION_PACKAGE)) return@classDefForEach
            val hits = classDef.methods.mapNotNull { method ->
                val instructions = method.implementation?.instructions?.toList()
                    ?: return@mapNotNull null
                val replacements = instructions.indices.mapNotNull { index ->
                    seenFieldReadReplacement(instructions, index)?.let { index to it }
                }
                if (replacements.isEmpty()) null else method to replacements
            }
            if (hits.isEmpty()) return@classDefForEach

            val mutableClass = mutableClassDefBy(classDef.type)
            hits.forEach { (method, replacements) ->
                val mutableMethod = mutableClass.methods.first {
                    it.name == method.name &&
                        it.parameterTypes == method.parameterTypes &&
                        it.returnType == method.returnType
                }
                val isGetter = method.returnType == "Z" && method.parameterTypes.isEmpty()
                if (classDef.type == REGULAR_STORY_CARD && isGetter) cardSeenGetters += method.name
                replacements.forEach { (index, replacement) ->
                    mutableMethod.replaceInstruction(index, replacement)
                    replaced++
                }
            }
        }
        if (replaced == 0) {
            throw PatchException("View stories anonymously: no read of a seen field found")
        }

        // The extension asks a story card whether it is seen. The getter is the no-argument boolean
        // of the story card class that reads is_seen_by_viewer, so its name comes from the reads
        // replaced above.
        val cardSeenGetter = cardSeenGetters.singleOrNull()
            ?: throw PatchException(
                "View stories anonymously: expected 1 seen getter on $REGULAR_STORY_CARD, " +
                    "found $cardSeenGetters",
            )
        if (mutableClassDefBy(STORY_CARD).methods.none {
                it.name == cardSeenGetter && it.returnType == "Z" && it.parameterTypes.isEmpty()
            }
        ) {
            throw PatchException("View stories anonymously: $STORY_CARD has no $cardSeenGetter()Z")
        }
        val isCardSeen = mutableClassDefBy(EXTENSION_CLASS).methods.single { it.name == "isCardSeen" }
        isCardSeen.removeInstructions(0, isCardSeen.implementation!!.instructions.size)
        isCardSeen.addInstructions(
            0,
            """
                check-cast p0, $STORY_CARD
                invoke-virtual { p0 }, $STORY_CARD->$cardSeenGetter()Z
                move-result v0
                return v0
            """,
        )

        enableStatus("anonymousStoryViews")

        if (canFilterViews) {
            try {
                wireStorySeenButton(sender, classDefBy(helper.definingClass))
                enableStatus("storySeenButton")
            } catch (moved: PatchException) {
                patchLog.warning("${moved.message}. Mark as seen button skipped.")
            }
        }
    }
}

/** The register moves that can stand between the constant and the read. */
private val MOVES = setOf(
    Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
    Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
    Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16,
)

/**
 * Returns a same-width static replacement when the instruction at [index] is a
 * `TreeJNI.getBooleanValue(I)Z` read of one of [SEEN_FIELDS]. The constant can stand a few
 * instructions earlier, when the code moves the tree into place in between, but no instruction in
 * between can write the hash register.
 */
internal fun seenFieldReadReplacement(
    instructions: List<Instruction>,
    index: Int,
): String? {
    val invoke = instructions.getOrNull(index) ?: return null
    val reference = (invoke as? ReferenceInstruction)?.reference as? MethodReference ?: return null
    if (reference.definingClass != TREE || reference.name != "getBooleanValue" ||
        reference.parameterTypes.map(Any::toString) != listOf("I") || reference.returnType != "Z"
    ) return null

    val (treeRegister, hashRegister, isRange) = when (invoke.opcode) {
        Opcode.INVOKE_VIRTUAL -> {
            val call = invoke as? FiveRegisterInstruction ?: return null
            if (call.registerCount != 2) return null
            Triple(call.registerC, call.registerD, false)
        }
        Opcode.INVOKE_VIRTUAL_RANGE -> {
            val call = invoke as? RegisterRangeInstruction ?: return null
            if (call.registerCount != 2) return null
            Triple(call.startRegister, call.startRegister + 1, true)
        }
        else -> return null
    }

    for (previous in index - 1 downTo maxOf(0, index - 4)) {
        val instruction = instructions[previous]
        val writes = (instruction as? OneRegisterInstruction)?.registerA == hashRegister
        if (instruction.opcode == Opcode.CONST && writes) {
            if ((instruction as NarrowLiteralInstruction).narrowLiteral !in SEEN_FIELDS) return null
            return if (isRange) {
                "invoke-static/range { v$treeRegister .. v$hashRegister }, $IS_SEEN"
            } else {
                "invoke-static { v$treeRegister, v$hashRegister }, $IS_SEEN"
            }
        }
        if (writes || instruction.opcode !in MOVES) return null
    }
    return null
}
