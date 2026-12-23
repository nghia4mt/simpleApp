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
import app.morphe.patches.messenger.shared.allStrings
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.hookId
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.originalClassName
import app.morphe.patches.messenger.shared.parameterRegister
import app.morphe.patches.messenger.shared.redexStringTables
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags

/** Strips the reported online flag while Appear offline is on. */
private const val PRESENCE_BOOLEAN_HOOK = "$HOOKS_CLASS->shouldReportOnline(Z)Z"

/**
 * Presence reporting only lives in Messenger's own presence/MQTT packages.
 * Scanning arbitrary `LX/...` classes (Maps, Thrift, ...) matched unrelated methods and
 * could break startup, so every hook is scoped to these prefixes.
 */
private val PRESENCE_CLASS_PREFIXES = listOf(
    "Lcom/facebook/presence/",
    "Lcom/facebook/messaging/presence/",
    "Lcom/facebook/mqtt/",
)

/** Strings that only appear in active-status / presence code paths. */
private val PRESENCE_MARKERS = listOf(
    "/t_p",
    "/orca_presence",
    "orca_presence",
    "presence_state",
    "active_status",
    "activeStatus",
    "online_status",
)

/** Method names (or deobfuscated source names) that report presence. */
private val PRESENCE_NAME_MARKERS = listOf(
    "shouldReportOnline",
    "isPresenceActive",
    "setActiveStatus",
    "activeStatus",
    "ActiveStatus",
    "presence",
    "Presence",
    "isOnline",
    "setOnline",
    "reportOnline",
    "markOnline",
)

private fun String.isPresenceClass(): Boolean =
    PRESENCE_CLASS_PREFIXES.any { startsWith(it) }

private fun String.isPresenceValue(): Boolean =
    PRESENCE_MARKERS.any { contains(it, ignoreCase = true) }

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
            if (!cls.type.isPresenceClass()) continue

            for (method in cls.methods) {
                if (method.implementation == null) continue
                if (method.name == "<init>" || method.name == "<clinit>") continue

                // Only trailing boolean online/active flags can be safely rewritten in place.
                if (method.parameterTypes.lastOrNull()?.toString() != "Z") continue

                val nameHit = method.name.isPresenceMethodName()
                    || method.originalClassName().orEmpty().isPresenceMethodName()
                val stringHit = method.allStrings(tables).any { it.isPresenceValue() }
                if (!nameHit && !stringHit) continue

                val mutable = mutableClassDefByOrNull(cls.type)?.methods?.firstOrNull {
                    it.name == method.name
                        && it.parameterTypes == method.parameterTypes
                        && it.returnType == method.returnType
                } ?: continue

                val slot = method.parameterTypes.size - 1 +
                    if (AccessFlags.STATIC.isSet(method.accessFlags)) 0 else 1
                val register = try {
                    method.parameterRegister(slot)
                } catch (e: PatchException) {
                    null
                }
                if (register == null) {
                    messengerLog.warning(
                        "Skipped appear-offline hook on ${method.hookId()}: boolean parameter register not found",
                    )
                    continue
                }

                if (mutable.tryInject(PRESENCE_BOOLEAN_HOOK, "move-result", register)) {
                    hookedCount++
                }
            }
        }

        if (hookedCount > 0) {
            enableMessengerStatus("appearOffline")
        } else {
            messengerLog.warning("No Messenger active-status hooks matched this APK build.")
        }
    }
}
