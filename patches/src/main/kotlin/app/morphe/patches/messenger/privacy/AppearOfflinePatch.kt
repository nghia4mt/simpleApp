/*
 * Feature for simpleApp: Appear offline.
 * Targeted Messenger 588-591 presence hooks adapted from SysAdminDoc/HushMessenger (GPL-3.0).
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
import app.morphe.patches.messenger.shared.code
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.hookId
import app.morphe.patches.messenger.shared.jumpTargets
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.originalClassName
import app.morphe.patches.messenger.shared.parameterRegister
import app.morphe.patches.messenger.shared.redexStringTables
import app.morphe.patches.messenger.shared.ref
import app.morphe.patches.messenger.shared.stringLiterals
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/** Strips the reported online flag while Appear offline is on. */
private const val PRESENCE_BOOLEAN_HOOK = "$HOOKS_CLASS->shouldReportOnline(Z)Z"

/** Downgrades PresenceStatus.ACTIVE to PresenceStatus.IDLE on the gateway presence stream. */
private const val PRESENCE_STATUS_HOOK = "$HOOKS_CLASS->presenceToOthers(Ljava/lang/Object;)Ljava/lang/Object;"

private const val PRESENCE_MANAGER = "Lcom/facebook/presence/DefaultPresenceManager;"
private const val FB_SHARED_PREFERENCES = "Lcom/facebook/prefs/shared/FbSharedPreferences;"
private const val REPORT_USER_STATUS = "UnifiedPresenceMailboxImpl.reportUserStatus"
private const val FOREGROUND_AVAILABILITY = "make_user_available_when_in_foreground"
private const val CLIENT_SETTINGS_TOPIC = "/set_client_settings"
private const val JSON_PUT_BOOLEAN = "Lorg/json/JSONObject;->put(Ljava/lang/String;Z)Lorg/json/JSONObject;"
private const val UPDATE_APP_STATE = "updateAppState"
private const val MSYS_PRESENCE_UPDATE =
    "messaging.presence.msyswritepath.msyspresenceupdate.MsysPresenceUpdateImplementation"
private const val PRESENCE_WRITE_REQUEST = "Lcom/facebook/presence/model/upi/PresenceWriteRequest;"
private const val PRESENCE_STATUS = "Lcom/facebook/presence/model/upi/PresenceStatus;"
private val PRESENCE_WRITE_PARAMETERS = listOf(
    "Lcom/facebook/presence/model/upi/AppState;",
    "Lcom/facebook/presence/model/upi/PresencePollingMode;",
    PRESENCE_STATUS,
    "Lcom/facebook/presence/model/upi/PresenceWriteRequestType;",
    "Ljava/lang/Long;",
    "Ljava/lang/String;",
)

/**
 * Presence reporting only lives in Messenger's own presence/MQTT packages.
 * Scanning arbitrary `LX/...` classes (Maps, Thrift, ...) matched unrelated methods and
 * could break startup, so every fallback hook is scoped to these prefixes.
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

private fun Method.isSelfStatusReport(): Boolean =
    definingClass == PRESENCE_MANAGER &&
        returnType == "V" &&
        implementation != null &&
        !AccessFlags.STATIC.isSet(accessFlags) &&
        parameterTypes.map { it.toString() } == listOf("Z") &&
        REPORT_USER_STATUS in stringLiterals()

private fun Method.isAppStateReport(): Boolean =
    returnType == "V" &&
        implementation != null &&
        !AccessFlags.STATIC.isSet(accessFlags) &&
        parameterTypes.map { it.toString() } == listOf("Z") &&
        stringLiterals().containsAll(setOf(UPDATE_APP_STATE, MSYS_PRESENCE_UPDATE))

private fun Method.isPresenceWrite(): Boolean =
    definingClass == PRESENCE_WRITE_REQUEST &&
        name == "<init>" &&
        implementation != null &&
        parameterTypes.map { it.toString() } == PRESENCE_WRITE_PARAMETERS

private fun Method.isAvailabilitySetting(): Boolean =
    returnType == "V" &&
        implementation != null &&
        !AccessFlags.STATIC.isSet(accessFlags) &&
        parameterTypes.size == 2 &&
        parameterTypes[0].toString() == FB_SHARED_PREFERENCES &&
        stringLiterals().containsAll(setOf(FOREGROUND_AVAILABILITY, CLIENT_SETTINGS_TOPIC))

private fun Method.availabilityPut(): Pair<Int, Int>? {
    val code = code()
    val flags = code.indices.filter {
        (code[it].ref() as? StringReference)?.string == FOREGROUND_AVAILABILITY
    }
    if (flags.size != 1) return null
    val put = flags.single() + 1
    val call = code.getOrNull(put) ?: return null
    if (call.opcode != Opcode.INVOKE_VIRTUAL || call.ref()?.toString() != JSON_PUT_BOOLEAN) return null
    val args = call as? FiveRegisterInstruction ?: return null
    if (args.registerCount != 3 || put in jumpTargets()) return null
    return put to args.registerE
}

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
        val hookedIds = mutableSetOf<String>()
        var hookedCount = 0

        // 1. Targeted Messenger 588-591 presence hooks (MSYS, gateway stream, and legacy MQTT).
        for (cls in classes) {
            for (method in cls.methods) {
                val isSelf = method.isSelfStatusReport()
                val isAppState = !isSelf && method.isAppStateReport()
                val isWrite = !isSelf && !isAppState && method.isPresenceWrite()
                val isAvail = !isSelf && !isAppState && !isWrite && method.isAvailabilitySetting()
                if (!isSelf && !isAppState && !isWrite && !isAvail) continue

                val mutable = mutableClassDefByOrNull(cls.type)?.methods?.firstOrNull {
                    it.name == method.name &&
                        it.parameterTypes == method.parameterTypes &&
                        it.returnType == method.returnType
                } ?: continue

                if (isWrite) {
                    val statusReg = runCatching { mutable.parameterRegister(3) }.getOrNull() ?: continue
                    if (statusReg !in 0..15 || 0 in mutable.jumpTargets()) continue
                    val ok = try {
                        mutable.addInstructions(
                            0,
                            """
                            invoke-static {v$statusReg}, $PRESENCE_STATUS_HOOK
                            move-result-object v$statusReg
                            check-cast v$statusReg, $PRESENCE_STATUS
                            """.trimIndent(),
                        )
                        true
                    } catch (e: PatchException) {
                        messengerLog.warning("Skipped presence write hook on ${mutable.hookId()}: ${e.message}")
                        false
                    }
                    if (ok) {
                        hookedIds.add(method.hookId())
                        hookedCount++
                    }
                    continue
                }

                if (isSelf || isAppState) {
                    val statusReg = runCatching { mutable.parameterRegister(1) }.getOrNull() ?: continue
                    if (statusReg !in 0..15 || 0 in mutable.jumpTargets()) continue
                    if (mutable.tryInject(PRESENCE_BOOLEAN_HOOK, "move-result", statusReg)) {
                        hookedIds.add(method.hookId())
                        hookedCount++
                    }
                    continue
                }

                val put = mutable.availabilityPut() ?: continue
                val (putIndex, valueReg) = put
                if (valueReg !in 0..15) continue
                val ok = try {
                    mutable.addInstructions(
                        putIndex,
                        "invoke-static {v$valueReg}, $PRESENCE_BOOLEAN_HOOK\nmove-result v$valueReg",
                    )
                    true
                } catch (e: PatchException) {
                    messengerLog.warning("Skipped client-settings hook on ${mutable.hookId()}: ${e.message}")
                    false
                }
                if (ok) {
                    hookedIds.add(method.hookId())
                    hookedCount++
                }
            }
        }

        // 2. Scoped fallback for any additional presence boolean reporting methods.
        for (cls in classes) {
            if (!cls.type.isPresenceClass()) continue

            for (method in cls.methods) {
                if (method.implementation == null) continue
                if (method.name == "<init>" || method.name == "<clinit>") continue
                if (method.hookId() in hookedIds) continue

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
                    hookedIds.add(method.hookId())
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
