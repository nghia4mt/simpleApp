/*
 * Feature for simpleApp: Appear offline.
 */
package app.morphe.patches.messenger.privacy

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.messenger.misc.extension.messengerExtensionPatch
import app.morphe.patches.messenger.misc.settings.messengerSettingsPatch
import app.morphe.patches.messenger.shared.HOOKS_CLASS
import app.morphe.patches.messenger.shared.STRING
import app.morphe.patches.messenger.shared.allStrings
import app.morphe.patches.messenger.shared.canInjectSwitch
import app.morphe.patches.messenger.shared.code
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.hookId
import app.morphe.patches.messenger.shared.injectSwitch
import app.morphe.patches.messenger.shared.jumpTargets
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.originalClassName
import app.morphe.patches.messenger.shared.parameterRegister
import app.morphe.patches.messenger.shared.redexStringTables
import app.morphe.patches.messenger.shared.ref
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/** Strips the reported online flag / drops presence publishes while Appear offline is on. */
private const val PRESENCE_BOOLEAN_HOOK = "$HOOKS_CLASS->shouldReportOnline(Z)Z"

/** Replaces a presence topic string with null while Appear offline is on. */
private const val PRESENCE_TOPIC_HOOK = "$HOOKS_CLASS->filterPresenceTopic($STRING)$STRING"

/** Early-returns from a whole presence reporting method while Appear offline is on. */
private const val PRESENCE_SWITCH_HOOK = "$HOOKS_CLASS->appearOffline()Z"

/** Strings that only appear in active-status / presence code paths. */
private val STRICT_PRESENCE_MARKERS = listOf(
    "/t_p",
    "/orca_presence",
    "orca_presence",
    "presence_state",
    "active_status",
)

/** Broader set used to recognise presence methods. */
private val LOOSE_PRESENCE_MARKERS = STRICT_PRESENCE_MARKERS + listOf(
    "presence",
    "activeStatus",
    "online_status",
    "isOnline",
)

/** Method names (or deobfuscated source names) that report presence. */
private val PRESENCE_NAME_MARKERS = listOf(
    "activeStatus",
    "presence",
    "Presence",
    "isOnline",
    "setOnline",
    "reportOnline",
    "markOnline",
)

private const val MAX_TOPIC_HOOKS_PER_METHOD = 4

private fun String.isStrictPresenceValue(): Boolean =
    STRICT_PRESENCE_MARKERS.any { contains(it, ignoreCase = true) }

private fun String.isLoosePresenceValue(): Boolean =
    LOOSE_PRESENCE_MARKERS.any { contains(it, ignoreCase = true) }

private fun String.isPresenceMethodName(): Boolean =
    PRESENCE_NAME_MARKERS.any { contains(it) }

/** Smali that pipes [register] through [reference], writing the result back to the same register. */
private fun pipeSmali(reference: String, register: Int, moveResult: String?): String {
    val invoke = if (register > 15) {
        "invoke-static/range {v$register .. v$register}, $reference"
    } else {
        "invoke-static {v$register}, $reference"
    }
    return if (moveResult == null) invoke else "$invoke\n$moveResult v$register"
}

private fun MutableMethod.tryInject(hook: String, moveResult: String?, register: Int): Boolean =
    try {
        addInstructions(0, pipeSmali(hook, register, moveResult))
        true
    } catch (e: PatchException) {
        messengerLog.warning("Skipped appear-offline hook on ${hookId()}: ${e.message}")
        false
    }

val appearOfflinePatch = patch(
    name = "Appear offline",
    description = "Stops Messenger from reporting your active status so other people always " +
        "see you as offline.",
    default = true,
) {
    dependsOn(messengerExtensionPatch, messengerSettingsPatch)
    compatibleWith(*AppCompatibilities.messenger())

    executeBytecode {
        val classes = messengerClasses()
        val tables = redexStringTables(classes)
        var hookedCount = 0

        for (cls in classes) {
            for (method in cls.methods) {
                if (method.implementation == null) continue

                val strings = method.allStrings(tables)
                val strictPresence = strings.any { it.isStrictPresenceValue() }
                val loosePresence = strictPresence || strings.any { it.isLoosePresenceValue() }
                if (!loosePresence) continue
                val nameHit = method.name.isPresenceMethodName()
                    || method.originalClassName().orEmpty().isPresenceMethodName()

                val mutable = mutableClassDefByOrNull(cls.type)?.methods?.firstOrNull {
                    it.name == method.name
                        && it.parameterTypes == method.parameterTypes
                        && it.returnType == method.returnType
                } ?: continue

                val targets = method.jumpTargets()

                // 1. Presence reporter that can short-circuit: drop the whole call.
                if (nameHit && mutable.canInjectSwitch()) {
                    val switched = try {
                        mutable.injectSwitch(PRESENCE_SWITCH_HOOK)
                        true
                    } catch (e: PatchException) {
                        messengerLog.warning(
                            "Skipped appear-offline switch on ${method.hookId()}: ${e.message}",
                        )
                        false
                    }
                    if (switched) {
                        hookedCount++
                        continue
                    }
                }

                // 2. Trailing boolean online/active flag: force it to false.
                val parameters = method.parameterTypes.map { it.toString() }
                if ((strictPresence || nameHit) && parameters.lastOrNull() == "Z" && 0 !in targets) {
                    val slot = parameters.size - 1 +
                        if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1
                    val register = try {
                        method.parameterRegister(slot)
                    } catch (e: PatchException) {
                        null
                    }
                    if (register != null && mutable.tryInject(PRESENCE_BOOLEAN_HOOK, "move-result", register)) {
                        hookedCount++
                        continue
                    }
                }

                // 3. Presence topic constants: hand them to the extension so they can be dropped.
                val code = method.code()
                val sites = code.withIndex().mapNotNull { (index, insn) ->
                    if (insn.opcode != Opcode.CONST_STRING
                        && insn.opcode != Opcode.CONST_STRING_JUMBO
                    ) return@mapNotNull null
                    val value = (insn.ref() as? StringReference)?.string ?: return@mapNotNull null
                    if (!value.isStrictPresenceValue()) return@mapNotNull null
                    val at = index + 1
                    if (at in targets || at >= code.size) return@mapNotNull null
                    val register = (insn as? OneRegisterInstruction)?.registerA
                        ?: return@mapNotNull null
                    at to register
                }.take(MAX_TOPIC_HOOKS_PER_METHOD)

                var methodHooks = 0
                // Highest index first so earlier insertion points stay valid.
                for ((at, register) in sites.sortedByDescending { it.first }) {
                    try {
                        mutable.addInstructions(
                            at,
                            pipeSmali(PRESENCE_TOPIC_HOOK, register, "move-result-object"),
                        )
                        methodHooks++
                    } catch (e: PatchException) {
                        messengerLog.warning(
                            "Skipped presence topic hook on ${method.hookId()}[$at]: ${e.message}",
                        )
                    }
                }
                hookedCount += methodHooks
            }
        }

        if (hookedCount > 0) {
            enableMessengerStatus("appearOffline")
        } else {
            messengerLog.warning("No Messenger active-status hooks matched this APK build.")
        }
    }
}
