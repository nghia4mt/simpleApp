/*
 * Copyright 2026 simpleApp contributors
 * https://github.com/nghia4mt/simpleApp
 *
 * Built on icysymmetra/tiktok-patches-for-morphe (GPL-3.0).
 */
package app.morphe.patches.tiktok.interaction.gesture

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.SettingsStatusLoadFingerprint
import app.morphe.patches.tiktok.misc.settings.configurableBytecodePatch as bytecodePatch
import app.morphe.patches.tiktok.misc.settings.settingsPatch
import app.morphe.patches.tiktok.shared.requireLocals
import app.morphe.util.addInstruction
import app.morphe.util.addInstructions
import app.morphe.util.addInstructionsWithLabels
import app.morphe.util.getReference
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION = "Lapp/morphe/extension/tiktok/interaction/GestureActions;"
private const val SEEK_EXTENSION = "Lapp/morphe/extension/tiktok/interaction/FeedSeek;"
private const val COMMENT_CLASS = "Lcom/ss/android/ugc/aweme/feed/assem/videocomment/VideoCommentAssem;"

/**
 * Every place a double tap on a video turns into a like on global TikTok.
 */
internal val doubleTapRouteMethods = listOf(
    "Lcom/ss/android/ugc/aweme/feed/panel/BaseListFragmentPanel;" to "handleDoubleClick",
    "Lcom/ss/android/ugc/feed/platform/panel/digg/DiggPanelComponent;" to "handleDoubleClick",
    "Lcom/ss/android/ugc/aweme/feed/landscape/LandscapeFragmentPanel;" to "handleDoubleClick",
)

private fun doubleTapRoute(owner: String, method: String) = Fingerprint(
    definingClass = owner,
    name = method,
    parameters = listOf("Landroid/view/MotionEvent;"),
    returnType = "V",
)

internal object FeedTapTimerFingerprint : Fingerprint(
    name = "onTouch",
    returnType = "Z",
    parameters = listOf("Landroid/view/View;", "Landroid/view/MotionEvent;"),
    strings = listOf("handler do not sendMessage MSG_TAG, shouldInterceptClick = "),
    filters = listOf(
        methodCall(definingClass = VIEW_CONFIGURATION, name = "getDoubleTapTimeout", returnType = "I"),
    ),
)

private const val VIEW_CONFIGURATION = "Landroid/view/ViewConfiguration;"

internal fun Method.doubleTapTimeoutReads(): List<Int> {
    val instructions = implementation?.instructions?.toList() ?: return emptyList()
    return instructions.indices.filter { index ->
        instructions[index].opcode == Opcode.INVOKE_STATIC &&
            instructions[index].getReference<MethodReference>()?.let {
                it.definingClass == VIEW_CONFIGURATION && it.name == "getDoubleTapTimeout"
            } == true &&
            instructions.getOrNull(index + 1)?.opcode == Opcode.MOVE_RESULT
    }.map { it + 1 }
}

private object PlayerProgressFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/feed/controller/PlayerController;",
    name = "onPlayProgressChange",
    returnType = "V",
    parameters = listOf("Ljava/lang/String;", "J", "J"),
)

private object CommentViewFingerprint : Fingerprint(
    definingClass = COMMENT_CLASS,
    name = "onViewCreated",
    parameters = listOf("Landroid/view/View;"),
    returnType = "V",
)

private object CommentBindFingerprint : Fingerprint(
    definingClass = COMMENT_CLASS,
    parameters = listOf("Ljava/lang/Object;"),
    returnType = "V",
)

@Suppress("unused")
val doubleTapPatch = bytecodePatch(
    name = "Double-tap controls",
    description = "Lets a double tap on a video do nothing, open its comments, copy the link, " +
        "save the sound or the cover, name the song with Shazam, jump back or forward, or set a " +
        "sleep timer instead of liking it, so you don't like videos by accident. Defaults to Do " +
        "nothing; configure in simpleApp settings > Feed screen.",
    default = true,
) {
    category("Interaction")
    compatibleWith(*AppCompatibilities.tiktok())
    dependsOn(settingsPatch, sharedExtensionPatch)

    execute {
        doubleTapRouteMethods.forEach { (owner, name) ->
            doubleTapRoute(owner, name).method.apply {
                requireLocals("Double tap", 1)
                val event = implementation!!.registerCount - 1
                addInstructionsWithLabels(
                    0,
                    """
                        invoke-static/range { v$event .. v$event }, $EXTENSION->onDoubleTap(Landroid/view/MotionEvent;)Z
                        move-result v0
                        if-eqz v0, :original
                        return-void
                    """,
                    ExternalLabel("original", getInstruction(0)),
                )
            }
        }
        FeedTapTimerFingerprint.method.apply {
            val reads = doubleTapTimeoutReads()
            if (reads.isEmpty()) {
                throw PatchException("Double tap: the feed's tap timer no longer reads the double tap timeout")
            }
            reads.asReversed().forEach { index ->
                val register = getInstruction<OneRegisterInstruction>(index).registerA
                addInstructions(
                    index + 1,
                    """
                        invoke-static/range { v$register .. v$register }, $EXTENSION->feedDoubleTapTimeout(I)I
                        move-result v$register
                    """,
                )
            }
        }
        PlayerProgressFingerprint.method.addInstruction(
            0,
            "invoke-static/range { p0 .. p5 }, " +
                "$SEEK_EXTENSION->recordProgress(Ljava/lang/Object;Ljava/lang/String;JJ)V",
        )
        CommentViewFingerprint.method.addInstruction(
            0,
            "invoke-static/range { p0 .. p1 }, $EXTENSION->registerCommentView(Ljava/lang/Object;Landroid/view/View;)V",
        )
        CommentBindFingerprint.method.addInstruction(
            0,
            "invoke-static/range { p0 .. p1 }, $EXTENSION->bindCommentView(Ljava/lang/Object;Ljava/lang/Object;)V",
        )
        SettingsStatusLoadFingerprint.method.addInstruction(
            0,
            "invoke-static {}, Lapp/morphe/extension/tiktok/settings/SettingsStatus;->enableDoubleTap()V",
        )
    }
}
