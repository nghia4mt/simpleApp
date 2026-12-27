package app.morphe.patches.instagram.direct.screenshots

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_HOOKS_CLASS
import app.morphe.patches.instagram.shared.enableInstagramStatus
import app.morphe.patches.instagram.shared.instagramLog
import app.morphe.patches.instagram.shared.invokeRegisters
import app.morphe.patches.instagram.shared.jumpTargets
import app.morphe.patches.instagram.shared.localRegisterCount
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
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val PATCH_NAME = "Allow screenshots"
private const val FLAG_SECURE = 0x2000L
private const val WINDOW_TYPE = "Landroid/view/Window;"
private const val STRING_TYPE = "Ljava/lang/String;"
private const val SET_WINDOW_FLAGS = "$WINDOW_TYPE->setFlags(II)V"
private const val ADD_WINDOW_FLAGS = "$WINDOW_TYPE->addFlags(I)V"

private val WINDOW_FLAG_HOOKS = mapOf(
    SET_WINDOW_FLAGS to "$INSTAGRAM_HOOKS_CLASS->setWindowFlags(${WINDOW_TYPE}II)V",
    ADD_WINDOW_FLAGS to "$INSTAGRAM_HOOKS_CLASS->addWindowFlags(${WINDOW_TYPE}I)V",
)

private fun Method.isSecureWindowHelper(): Boolean {
    if (AccessFlags.STATIC.isSet(accessFlags) ||
        returnType != "V" ||
        parameterTypes.map(CharSequence::toString) != listOf(WINDOW_TYPE, STRING_TYPE)
    ) {
        return false
    }
    val code = readOnlyInstructions()
    return code.any { it.ref()?.toString() == SET_WINDOW_FLAGS } &&
        code.any { (it as? WideLiteralInstruction)?.wideLiteral == FLAG_SECURE }
}

private fun Instruction.windowFlagHookCall(): String? {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return null
    val target = WINDOW_FLAG_HOOKS[ref()?.toString()] ?: return null
    return when (this) {
        is RegisterRangeInstruction ->
            "invoke-static/range { v$startRegister .. v${startRegister + registerCount - 1} }, $target"
        else -> {
            val regs = invokeRegisters()
            if (regs.isEmpty()) {
                throw PatchException("$PATCH_NAME: unsupported Window flag invocation format ($opcode)")
            }
            regs.joinToString(prefix = "invoke-static { ", postfix = " }, $target") { "v$it" }
        }
    }
}

private fun BytecodePatchContext.bypassSecureWindowHelper() {
    val helpers = mutableListOf<Method>()
    classDefForEachReferencing(types = listOf(WINDOW_TYPE), names = listOf("setFlags")) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        cls.methods.filterTo(helpers) { it.isSecureWindowHelper() }
    }
    if (helpers.isEmpty()) {
        instagramLog.warning("$PATCH_NAME: secure window helper not found; relying on Window flag call routing only.")
        return
    }
    val helper = helpers.singleOrNull() ?: throw PatchException(
        "$PATCH_NAME: expected one secure window helper, found ${helpers.size}",
    )
    if (0 in helper.jumpTargets()) {
        throw PatchException("$PATCH_NAME: jump target lands at start of secure window helper")
    }
    val mutable = helper.mutableCopy(this)
    if (mutable.localRegisterCount() < 1) {
        throw PatchException("$PATCH_NAME: secure window helper needs at least 1 local register")
    }
    mutable.addInstructionsWithLabels(
        0,
        """
            invoke-static {}, $INSTAGRAM_HOOKS_CLASS->allowScreenshots()Z
            move-result v0
            if-eqz v0, :stock_secure
            return-void
        """.trimIndent(),
        ExternalLabel("stock_secure", mutable.getInstruction(0)),
    )
}

private fun BytecodePatchContext.routeWindowFlagCalls(): Int {
    val replacements = mutableListOf<Pair<Method, List<Pair<Int, String>>>>()
    classDefForEachReferencing(types = listOf(WINDOW_TYPE), names = listOf("setFlags", "addFlags")) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        for (method in cls.methods) {
            val code = method.readOnlyInstructions()
            if (code.isEmpty()) continue
            val sites = code.withIndex().mapNotNull { (index, insn) ->
                val hooked = insn.windowFlagHookCall() ?: return@mapNotNull null
                index to hooked
            }
            if (sites.isNotEmpty()) {
                replacements += method to sites
            }
        }
    }
    if (replacements.isEmpty()) {
        throw PatchException("$PATCH_NAME: found no Window.setFlags or Window.addFlags calls")
    }
    var routed = 0
    for ((method, sites) in replacements) {
        val mutable = method.mutableCopy(this)
        for ((index, smali) in sites) {
            mutable.replaceInstruction(index, smali)
            routed++
        }
    }
    return routed
}

@Suppress("unused")
val allowScreenshotsPatch = patch(
    name = PATCH_NAME,
    description = "Removes FLAG_SECURE window protection so screenshots and screen recording work " +
        "in disappearing media and restricted Instagram screens.",
    default = true,
) {
    dependsOn(instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    executeBytecode {
        requireInstagramStatus("allowScreenshots")
        bypassSecureWindowHelper()
        routeWindowFlagCalls()
        enableInstagramStatus("allowScreenshots")
    }
}
