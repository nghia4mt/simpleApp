/*
 * Forked from:
 * https://github.com/SysAdminDoc/Hushfacebook/blob/main/patches/src/main/kotlin/app/morphe/patches/facebook/stories/seen/StorySeenAnchors.kt
 * Copyright 2026 Hushfacebook contributors (GPL-3.0).
 *
 * Modified for simpleApp (Facebook), 2026: extracted only the minimal hooks
 * needed for the optional StorySeenButton ("Mark as seen" eye button).
 */
package app.morphe.patches.facebook.stories.anonymous

import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.facebook.feed.holdsString
import app.morphe.patches.facebook.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.facebook.misc.extension.requireLocals
import app.morphe.patches.facebook.misc.settings.declaredInHierarchy
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val ANONYMOUS_STORIES_CLASS = "$EXTENSION_PACKAGE/stories/AnonymousStories;"
internal const val STORY_SEEN_BUTTON_CLASS = "$EXTENSION_PACKAGE/stories/StorySeenButton;"

private const val FB_USER_SESSION = "Lcom/facebook/auth/usersession/FbUserSession;"
private const val STORY_VIEWER_ACTIVITY = "Lcom/facebook/stories/viewer/activity/StoryViewerActivity;"
private const val CARD_ID = "$STORY_CARD->getId()Ljava/lang/String;"

private const val SEND_ARGS =
    "Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;" +
        "Ljava/util/Map;Ljava/util/Set;Z"
private const val TO_SEND = "$ANONYMOUS_STORIES_CLASS->toSend($SEND_ARGS)Ljava/util/Set;"

private const val ON_CARD = "$STORY_SEEN_BUTTON_CLASS->onCard(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
private const val ON_CARD_LATER =
    "$STORY_SEEN_BUTTON_CLASS->onCardLater(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
private const val ON_ACTIVE = "$STORY_SEEN_BUTTON_CLASS->onActive(Ljava/lang/Object;)V"
private const val ON_STATE = "$STORY_SEEN_BUTTON_CLASS->onState(Ljava/lang/Object;)V"
private const val ON_REACTED =
    "$STORY_SEEN_BUTTON_CLASS->reacted(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"

private const val ACTIVATE_STATE = "Received onCardActivated when not attached"
private const val ACTIVATE_CARD = "Card object cannot be null"
private const val CARD_STATE_UPDATE = "updateState:StoryCardComponent.updateStoryCardState"
private const val LONG_PRESS_ACTIVE = "LONG_PRESS_ACTIVE"
private const val REACTION_NAME = "story_reaction_name"

private val SENDER_SHAPE = listOf(
    FB_USER_SESSION,
    "Ljava/lang/String;",
    "Ljava/lang/String;",
    "Ljava/lang/String;",
    "Ljava/util/Map;",
    "Ljava/util/Set;",
    "Z",
)

internal fun hasSendShape(sender: Method): Boolean {
    val parameters = sender.parameterTypes.map { it.toString() }
    return parameters.size == SENDER_SHAPE.size + 1 &&
        parameters.first().startsWith("L") &&
        parameters.drop(1) == SENDER_SHAPE
}

internal fun MutableMethod.filterViews() {
    requireLocals("View stories anonymously", 2)
    addInstructionsWithLabels(
        0,
        """
            invoke-static/range { p0 .. p8 }, $TO_SEND
            move-result-object v0
            if-nez v0, :answered
            return-void
            :answered
            move-object/from16 v1, p7
            if-eq v0, v1, :own
            const/4 v1, 0x0
            move-object/from16 p6, v1
            :own
            move-object/from16 p7, v0
        """,
    )
}

internal fun BytecodePatchContext.wireStorySeenButton(
    sender: Method,
    helperClass: ClassDef,
) {
    // 1. Fill AnonymousStories.send(...) stub so tapped held cards can be sent immediately.
    val sendStub = mutableClassDefBy(ANONYMOUS_STORIES_CLASS).methods.single { it.name == "send" }
    val callback = sender.parameterTypes.first().toString()
    val senderCall = "${sender.definingClass}->${sender.name}(${sender.parameterTypes.joinToString("")})V"
    sendStub.addInstructions(
        0,
        """
            check-cast p0, ${sender.definingClass}
            check-cast p1, $callback
            check-cast p2, $FB_USER_SESSION
            invoke-virtual/range { p0 .. p8 }, $senderCall
            return-void
        """,
    )

    // 2. Per-card seen helper method & delayed-count listener.
    val perCardShape = listOf(FB_USER_SESSION, STORY_BUCKET, STORY_CARD, helperClass.type, "Z")
    val perCard = helperClass.methods.singleOrNull {
        AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" && it.implementation != null &&
            it.parameterTypes.map(Any::toString) == perCardShape
    } ?: throw PatchException("Story seen button: expected 1 static per-card method in ${helperClass.type}")

    val helperSessionField = helperClass.fields.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.type == FB_USER_SESSION
    } ?: throw PatchException("Story seen button: expected 1 FbUserSession field in ${helperClass.type}")

    val countLater = findCountLater(helperClass)
        ?: throw PatchException("Story seen button: count-later listener not found in ${helperClass.type}")

    // 3. Active card activation in story controller.
    val activations = classDefByStrings(ACTIVATE_STATE, StringComparisonType.EQUALS)
        .flatMap { owner ->
            owner.methods.filter {
                !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
                    it.parameterTypes.size == 2 && holdsString(it, ACTIVATE_STATE) && holdsString(it, ACTIVATE_CARD)
            }.map { owner to it }
        }
    val (activationOwner, activation) = activations.singleOrNull()
        ?: throw PatchException("Story seen button: expected 1 onCardActivated method, found ${activations.size}")
    val storeIndex = activeCardStore(activation)
    if (storeIndex < 0) {
        throw PatchException("Story seen button: ${activationOwner.type}->${activation.name} has no StoryCard store")
    }

    // 4. Story card state updates & long-press flag.
    val updates = classDefByStrings(CARD_STATE_UPDATE, StringComparisonType.EQUALS)
        .flatMap { owner ->
            owner.methods.filter {
                !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
                    it.parameterTypes.size == 1 && it.parameterTypes.single().toString().startsWith("L") &&
                    holdsString(it, CARD_STATE_UPDATE)
            }.map { owner to it }
        }
    val cardState = updates.map { it.second.parameterTypes.single().toString() }.toSet().singleOrNull()
    if (updates.isEmpty() || cardState == null) {
        throw PatchException("Story seen button: expected card state update methods taking 1 state class")
    }
    val longPressField = classDefByStrings(LONG_PRESS_ACTIVE, StringComparisonType.EQUALS)
        .flatMap { owner -> owner.methods.mapNotNull { longPressFlag(it, cardState) } }
        .distinctBy { "${it.definingClass}->${it.name}" }
        .singleOrNull()
        ?: throw PatchException("Story seen button: expected 1 long-press flag on $cardState")

    // 5. Optional quick reaction hook (marks card seen when reacted to).
    val reaction = classDefByStrings(REACTION_NAME, StringComparisonType.EQUALS)
        .flatMap { owner ->
            owner.methods.filter { method ->
                val types = method.parameterTypes.map(Any::toString)
                AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" && types.size >= 4 &&
                    types[0] == method.definingClass &&
                    types.subList(1, 4) == listOf(FB_USER_SESSION, STORY_BUCKET, STORY_CARD) &&
                    holdsString(method, REACTION_NAME)
            }
        }.singleOrNull()

    // Apply all hooks now that every anchor is verified.
    mutableClassDefBy(helperClass.type).methods.single { it.sameAs(perCard) }.addInstructions(
        0,
        "invoke-static/range { p0 .. p2 }, $ON_CARD",
    )
    mutableClassDefBy(countLater.first.type).methods.single { it.sameAs(countLater.second) }.addInstructions(
        0,
        "invoke-static/range { p1 .. p3 }, $ON_CARD_LATER",
    )
    val mutableActivation = mutableClassDefBy(activationOwner.type).methods.single { it.sameAs(activation) }
    val activeReg = (mutableActivation.getInstruction(storeIndex) as OneRegisterInstruction).registerA
    mutableActivation.addInstructions(
        storeIndex + 1,
        "invoke-static/range { v$activeReg .. v$activeReg }, $ON_ACTIVE",
    )
    for ((owner, update) in updates) {
        mutableClassDefBy(owner.type).methods.single { it.sameAs(update) }.addInstructions(
            0,
            "invoke-static/range { p1 .. p1 }, $ON_STATE",
        )
    }
    reaction?.let { send ->
        mutableClassDefBy(send.definingClass).methods.single { it.sameAs(send) }.addInstructions(
            0,
            "invoke-static/range { p1 .. p3 }, $ON_REACTED",
        )
    }

    // Fill StorySeenButton stubs.
    val buttonClass = mutableClassDefBy(STORY_SEEN_BUTTON_CLASS)
    buttonClass.methods.single { it.name == "cardId" }.addInstructions(
        0,
        """
            check-cast p0, $STORY_CARD
            invoke-virtual/range { p0 .. p0 }, $CARD_ID
            move-result-object p0
            return-object p0
        """,
    )
    buttonClass.methods.single { it.name == "longPressed" }.addInstructions(
        0,
        """
            check-cast p0, ${longPressField.definingClass}
            iget-boolean p0, p0, ${longPressField.definingClass}->${longPressField.name}:Z
            return p0
        """,
    )
    buttonClass.methods.single { it.name == "helperSession" }.addInstructions(
        0,
        """
            check-cast p0, ${helperClass.type}
            iget-object p0, p0, ${helperClass.type}->${helperSessionField.name}:$FB_USER_SESSION
            return-object p0
        """,
    )

    // Hook StoryViewerActivity lifecycle.
    declaredInHierarchy(STORY_VIEWER_ACTIVITY, "onCreate", "Landroid/os/Bundle;").addInstructions(
        0,
        "invoke-static/range { p0 .. p0 }, $STORY_SEEN_BUTTON_CLASS->activityCreated(Landroid/app/Activity;)V",
    )
    declaredInHierarchy(STORY_VIEWER_ACTIVITY, "onResume").addInstructions(
        0,
        "invoke-static/range { p0 .. p0 }, $STORY_SEEN_BUTTON_CLASS->activityResumed(Landroid/app/Activity;)V",
    )
    declaredInHierarchy(STORY_VIEWER_ACTIVITY, "onPause").addInstructions(
        0,
        "invoke-static/range { p0 .. p0 }, $STORY_SEEN_BUTTON_CLASS->activityPaused(Landroid/app/Activity;)V",
    )
    declaredInHierarchy(STORY_VIEWER_ACTIVITY, "onDestroy").addInstructions(
        0,
        "invoke-static/range { p0 .. p0 }, $STORY_SEEN_BUTTON_CLASS->activityDestroyed(Landroid/app/Activity;)V",
    )
}

private fun BytecodePatchContext.findCountLater(helper: ClassDef): Pair<ClassDef, Method>? {
    val made = helper.methods.filter {
        !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
            it.parameterTypes.map(Any::toString) == listOf(STORY_BUCKET, STORY_CARD)
    }.flatMap { method ->
        method.implementation?.instructions?.toList().orEmpty().mapNotNull { instruction ->
            if (instruction.opcode != Opcode.INVOKE_DIRECT && instruction.opcode != Opcode.INVOKE_DIRECT_RANGE) {
                return@mapNotNull null
            }
            val call = instruction.getReference<MethodReference>() ?: return@mapNotNull null
            val params = call.parameterTypes.map(Any::toString)
            if (call.name == "<init>" && params.size >= 4 &&
                params.take(3) == listOf(STORY_BUCKET, STORY_CARD, helper.type) &&
                params.last() == "Z" && params.drop(3).all { it.length == 1 }
            ) {
                call.definingClass to params
            } else {
                null
            }
        }
    }.toSet()
    val (type, shape) = made.singleOrNull() ?: return null
    val listener = classDefByOrNull(type) ?: return null
    val constructor = listener.methods.singleOrNull {
        it.name == "<init>" && it.parameterTypes.map(Any::toString) == shape && it.implementation != null
    } ?: return null
    return listener to constructor
}

private fun activeCardStore(method: Method): Int {
    val stores = method.implementation?.instructions?.withIndex()?.filter { (_, instruction) ->
        val ref = (instruction as? ReferenceInstruction)?.reference as? FieldReference
        instruction.opcode == Opcode.IPUT_OBJECT && ref != null && ref.type == STORY_CARD &&
            ref.definingClass == method.definingClass
    }.orEmpty()
    return stores.singleOrNull()?.index ?: -1
}

private fun longPressFlag(method: Method, state: String): FieldReference? {
    val code = method.implementation?.instructions?.toList() ?: return null
    val literal = code.indexOfFirst {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == LONG_PRESS_ACTIVE
    }
    if (literal < 2) return null
    val read = code[literal - 2]
    if (read.opcode != Opcode.IGET_BOOLEAN) return null
    val field = (read as ReferenceInstruction).reference as FieldReference
    return if (field.definingClass == state && field.type == "Z") field else null
}

private fun Method.sameAs(other: Method): Boolean =
    name == other.name && returnType == other.returnType &&
        parameterTypes.map(Any::toString) == other.parameterTypes.map(Any::toString)
