/*
 * Minimal shared helpers and fingerprints required by the kept TikTok patches.
 */
package app.morphe.patches.tiktok.shared

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.checkCast
import app.morphe.patches.shared.compat.AppCompatibilities
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** The builds the bundle declares. */
internal fun declaredVersions(): Set<String> =
    AppCompatibilities.tiktok().flatMap { it.targets }.mapNotNull { it.version }.toSet()

/**
 * Whether anything in the method lands on the instruction at [index]: a branch, a switch case or
 * an exception handler. Code put in front of such an instruction would be skipped on that path.
 */
internal fun Method.isBranchTarget(index: Int): Boolean {
    val body = implementation ?: return false
    val instructions = body.instructions.toList()
    val addresses = instructions.runningFold(0) { at, instruction -> at + instruction.codeUnits }
    val target = addresses.getOrNull(index) ?: return false
    val branched = instructions.indices.any { i ->
        val branch = instructions[i] as? OffsetInstruction ?: return@any false
        val landing = addresses[i] + branch.codeOffset
        if (branch.opcode == Opcode.PACKED_SWITCH || branch.opcode == Opcode.SPARSE_SWITCH) {
            val payload = instructions.getOrNull(addresses.indexOf(landing)) as? SwitchPayload
            payload?.switchElements?.any { addresses[i] + it.offset == target } == true
        } else {
            landing == target
        }
    }
    return branched || body.tryBlocks.any { block -> block.exceptionHandlers.any { it.handlerCodeAddress == target } }
}

internal data class StripSummary(
    val files: Int,
    val bytes: Long,
    val alreadyStripped: Boolean,
    val retainedLocales: Set<String>? = null,
    val missingLocales: Set<String> = emptySet(),
)

internal const val TOKEN_RESULT = "LX/0Kt0;->LIZ(LX/0L6q;)V"

internal const val ENTER_ROOM_CONFIG = "Lcom/bytedance/android/livesdkapi/session/EnterRoomConfig;"
internal const val LIVE_PLAY_FRAGMENT = "Lcom/bytedance/android/livesdk/chatroom/ui/LivePlayFragment;"

internal object LivePlayFragmentResumeFingerprint : Fingerprint(
    definingClass = LIVE_PLAY_FRAGMENT,
    name = "onResume",
    returnType = "V",
    parameters = listOf(),
)

internal object LikedListRequestFingerprint : Fingerprint(
    returnType = "Lcom/ss/android/ugc/aweme/feed/model/FeedItemList;",
    parameters = listOf(
        "Z", "Ljava/lang/String;", "Ljava/lang/String;", "I", "J", "I", "I", "I", "Z", "Ljava/lang/String;",
    ),
    strings = listOf("ProfileLikeApi", "max_cursor"),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

private const val PROFILE_USER_DESCRIPTOR = "Lcom/ss/android/ugc/profile/platform/base/data/ProfileUser;"
private const val USER_DESCRIPTOR = "Lcom/ss/android/ugc/aweme/profile/model/User;"
private const val CONVERSION_TAG = "convert_data_new_2_old"

internal object ProfileConversionFingerprint : Fingerprint(
    returnType = USER_DESCRIPTOR,
    parameters = listOf(USER_DESCRIPTOR, PROFILE_USER_DESCRIPTOR),
    strings = listOf(CONVERSION_TAG),
)

internal const val STICKER_API = "Lcom/ss/android/ugc/aweme/stickerstore/api/StickerApiV2;"

internal object StickerApiGetterFingerprint : Fingerprint(
    returnType = STICKER_API,
    parameters = listOf(),
    filters = listOf(checkCast(STICKER_API)),
    custom = { method, _ -> AccessFlags.STATIC.isSet(method.accessFlags) },
)

internal fun MethodReference.isSavedStickersRead(): Boolean {
    val parameters = parameterTypes.map { it.toString() }
    return definingClass == STICKER_API && returnType == "Ljava/lang/Object;" && parameters.size == 5 &&
        parameters.subList(0, 4) == listOf("J", "J", "Z", "Ljava/lang/String;")
}

internal object FeedPagerPageSelectedFingerprint : Fingerprint(
    definingClass = "Lcom/ss/android/ugc/aweme/common/widget/VerticalViewPager;",
    returnType = "V",
    parameters = listOf("I", "Z"),
    strings = listOf("VerticalViewPagercheckMultiInvokePageSelected>>>pos:"),
)

internal const val MAIN_ACTIVITY = "Lcom/ss/android/ugc/aweme/main/MainActivity;"

internal object MainNewIntentFingerprint : Fingerprint(
    definingClass = MAIN_ACTIVITY,
    name = "onNewIntent",
    returnType = "V",
    parameters = listOf("Landroid/content/Intent;"),
)

private const val TOP_TAB_LAYOUT_ABILITY =
    "Lcom/ss/android/ugc/aweme/homepage/ui/view/tab/top/TopTabLayoutAbility;"

internal fun isTopTabLayoutConstructor(method: Method): Boolean =
    method.definingClass == TOP_TAB_LAYOUT_ABILITY &&
        method.name == "<init>" &&
        method.returnType == "V" &&
        method.parameterTypes.size == 2 &&
        method.parameterTypes[0].startsWith("L") &&
        method.parameterTypes[1] == "Landroid/widget/FrameLayout;"

/** Whether the instruction writes [register], as itself or as the high half of a wide pair. */
internal fun Instruction.writes(register: Int): Boolean {
    val target = (this as? OneRegisterInstruction)?.registerA ?: return false
    return (opcode.setsRegister() && target == register) || (opcode.setsWideRegister() && target + 1 == register)
}
