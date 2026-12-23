/*
 * Feature for simpleApp: Hide People You May Know.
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
import app.morphe.patches.messenger.shared.redexStringTables
import app.morphe.patches.messenger.shared.ref
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/** Early-returns from a suggestion provider method while Hide People You May Know is on. */
private const val PYMK_SWITCH_HOOK = "$HOOKS_CLASS->hidePeopleYouMayKnow()Z"

/** Replaces a People You May Know identifier constant with an inert sentinel while enabled. */
private const val PYMK_IDENTIFIER_HOOK = "$HOOKS_CLASS->filterPymkIdentifier($STRING)$STRING"

/** Strings that only appear in People You May Know (friend suggestion) code paths. */
private val PYMK_IDENTIFIER_MARKERS = listOf(
    "people_you_may_know",
    "peopleyoumayknow",
    "people you may know",
    "pymk",
    "contact_suggestion",
    "contact_suggestions",
    "friend_suggestion",
    "friend_suggestions",
    "suggested_people",
    "you_may_know",
)

/** Method / deobfuscated source names that provide suggestion units. */
private val PYMK_NAME_MARKERS = listOf(
    "PeopleYouMayKnow",
    "peopleYouMayKnow",
    "people_you_may_know",
    "personsYouMayKnow",
    "Pymk",
    "PYMK",
    "ContactSuggestion",
    "contactSuggestion",
    "FriendSuggestion",
    "friendSuggestion",
    "SuggestedPeople",
    "suggestedPeople",
)

/** Upper bound of identifier constants rewritten inside a single method. */
private const val MAX_IDENTIFIER_HOOKS_PER_METHOD = 4

private fun String.isPymkIdentifier(): Boolean =
    PYMK_IDENTIFIER_MARKERS.any { contains(it, ignoreCase = true) }

private fun String.isPymkName(): Boolean =
    PYMK_NAME_MARKERS.any { contains(it) }

/** Smali that pipes [register] through [reference], writing the result back to the same register. */
private fun pipeSmali(reference: String, register: Int, moveResult: String?): String {
    val invoke = if (register > 15) {
        "invoke-static/range {v$register .. v$register}, $reference"
    } else {
        "invoke-static {v$register}, $reference"
    }
    return if (moveResult == null) invoke else "$invoke\n$moveResult v$register"
}

val hidePeopleYouMayKnowPatch = patch(
    name = "Hide People You May Know",
    description = "Hides the People You May Know (friend suggestions) sections and suggestion units " +
        "that Messenger renders in its feeds and tabs.",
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
                val identifierHit = strings.any { it.isPymkIdentifier() }
                val nameHit = method.name.isPymkName()
                    || method.originalClassName().orEmpty().isPymkName()
                    || cls.type.isPymkName()

                // Every hook requires string evidence, so unrelated methods are never touched.
                if (!identifierHit) continue

                val mutable = mutableClassDefByOrNull(cls.type)?.methods?.firstOrNull {
                    it.name == method.name
                        && it.parameterTypes == method.parameterTypes
                        && it.returnType == method.returnType
                } ?: continue

                // 1. Suggestion provider that can short-circuit: drop the whole call.
                if (nameHit && mutable.canInjectSwitch()) {
                    val switched = try {
                        mutable.injectSwitch(PYMK_SWITCH_HOOK)
                        true
                    } catch (e: PatchException) {
                        messengerLog.warning(
                            "Skipped People You May Know switch on ${method.hookId()}: ${e.message}",
                        )
                        false
                    }
                    if (switched) {
                        hookedCount++
                        continue
                    }
                }

                // 2. Identifier constants: hand them to the extension so they become inert.
                val targets = method.jumpTargets()
                val code = method.code()
                val sites = code.withIndex().mapNotNull { (index, insn) ->
                    if (insn.opcode != Opcode.CONST_STRING
                        && insn.opcode != Opcode.CONST_STRING_JUMBO
                    ) return@mapNotNull null
                    val value = (insn.ref() as? StringReference)?.string ?: return@mapNotNull null
                    if (!value.isPymkIdentifier()) return@mapNotNull null
                    val at = index + 1
                    if (at in targets || at >= code.size) {
                        messengerLog.warning(
                            "Skipped People You May Know identifier hook at branch target of ${method.hookId()}",
                        )
                        return@mapNotNull null
                    }
                    val register = (insn as? OneRegisterInstruction)?.registerA
                        ?: return@mapNotNull null
                    at to register
                }.take(MAX_IDENTIFIER_HOOKS_PER_METHOD)

                var methodHooks = 0
                // Highest index first so earlier insertion points stay valid.
                for ((at, register) in sites.sortedByDescending { it.first }) {
                    try {
                        mutable.addInstructions(
                            at,
                            pipeSmali(PYMK_IDENTIFIER_HOOK, register, "move-result-object"),
                        )
                        methodHooks++
                    } catch (e: PatchException) {
                        messengerLog.warning(
                            "Skipped People You May Know identifier hook on ${method.hookId()}[$at]: ${e.message}",
                        )
                    }
                }
                hookedCount += methodHooks
            }
        }

        if (hookedCount > 0) {
            enableMessengerStatus("hidePeopleYouMayKnow")
        } else {
            messengerLog.warning("No Messenger People You May Know hooks matched this APK build.")
        }
    }
}
