/*
 * Feature for simpleApp: Hide People You May Know.
 */
package app.morphe.patches.messenger.privacy

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.messenger.misc.extension.messengerExtensionPatch
import app.morphe.patches.messenger.misc.settings.messengerSettingsPatch
import app.morphe.patches.messenger.shared.HOOKS_CLASS
import app.morphe.patches.messenger.shared.allStrings
import app.morphe.patches.messenger.shared.canInjectSwitch
import app.morphe.patches.messenger.shared.code
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.hookId
import app.morphe.patches.messenger.shared.injectSwitch
import app.morphe.patches.messenger.shared.localRegisterCount
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.originalClassName
import app.morphe.patches.messenger.shared.parameterRegister
import app.morphe.patches.messenger.shared.ref
import app.morphe.patches.messenger.shared.redexStringTables
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue

/** Early-returns from a suggestion eligibility getter while Hide People You May Know is on. */
private const val PYMK_SWITCH_HOOK = "$HOOKS_CLASS->hidePeopleYouMayKnow()Z"

/**
 * Only these packages may host People You May Know (PYMK) eligibility logic. Everything else
 * is never scanned and never mutated, so unrelated startup code stays intact. Obfuscated
 * `LX/...` classes are included because in 591.1.0.72.94 PYMK hosts moved there; a class
 * still needs real PYMK evidence (marker strings or names) before any method is touched.
 */
private val PYMK_PACKAGE_PREFIXES = listOf(
    "Lcom/facebook/messaging/",
    "Lcom/facebook/contacts/",
    "LX/",
)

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

/** Class path / deobfuscated class name markers that identify a PYMK host class. */
private val PYMK_CLASS_MARKERS = listOf(
    "peopleyoumayknow",
    "people_you_may_know",
    "pymk",
    "contactsuggestion",
    "contact_suggestion",
    "friendsuggestion",
    "friend_suggestion",
    "suggestedpeople",
    "suggested_people",
    "youmayknow",
)

/** Name prefixes of boolean eligibility getters that gate suggestion rendering. */
private val PYMK_GETTER_PREFIXES = listOf(
    "shouldShow",
    "shouldDisplay",
    "shouldRender",
    "canShow",
    "canDisplay",
    "isPymk",
    "isPeopleYouMayKnow",
)

/** `View.GONE`; any visibility request on a PYMK container is rewritten to this value. */
private const val VIEW_GONE = "0x8"

/** Entry point a real `View` subclass calls from its `setVisibility(I)V` override. */
private const val VIEW_SET_VISIBILITY = "Landroid/view/View;->setVisibility(I)V"

private fun String.isPymkIdentifier(): Boolean =
    PYMK_IDENTIFIER_MARKERS.any { contains(it, ignoreCase = true) }

private fun String.isPymkName(): Boolean =
    PYMK_NAME_MARKERS.any { contains(it) }

private fun String.isPymkClassName(): Boolean =
    PYMK_CLASS_MARKERS.any { contains(it, ignoreCase = true) }

private fun String.isPymkGetterName(): Boolean =
    PYMK_GETTER_PREFIXES.any { startsWith(it) } || isPymkName()

/** Deobfuscated class name carried by Redex / source-debug annotations. */
private fun ClassDef.originalClassName(): String? {
    val annotation = annotations.firstOrNull {
        it.type == "Ldalvik/annotation/SourceDebugExtension;" ||
            it.type == "Lcom/facebook/redex/annotations/ObfuscatedName;"
    } ?: return null
    val value = annotation.elements.firstOrNull()?.value as? StringEncodedValue ?: return null
    return value.value
}

/** True when the class lives in a package that may legitimately host PYMK logic. */
private fun ClassDef.isInPymkPackage(): Boolean =
    PYMK_PACKAGE_PREFIXES.any { type.startsWith(it) }

/** True when the class itself is a People You May Know / contact suggestion host. */
private fun ClassDef.isPymkHost(): Boolean =
    type.isPymkClassName() || originalClassName().orEmpty().isPymkClassName()

/** Names a method may be known by: the smali name plus its deobfuscated source name. */
private fun Method.nameCandidates(): List<String> = listOfNotNull(name, originalClassName())

/**
 * A safe, side-effect free boolean eligibility getter: returning `false` simply suppresses the
 * suggestion instead of corrupting shared state. Covers `shouldShow...` / `isPymk...` getters and
 * bare `()Z` flag getters inside a PYMK host class.
 */
private fun Method.isSafePymkFlag(clsIsPymk: Boolean, hasPymkString: Boolean): Boolean {
    if (returnType != "Z" || implementation == null) return false
    if (name == "<init>" || name == "<clinit>") return false

    val names = nameCandidates()
    val pymkEvidence = clsIsPymk || hasPymkString || names.any { it.isPymkName() }
    if (!pymkEvidence) return false

    // Explicitly named eligibility getters are always safe to short-circuit.
    if (names.any { it.isPymkGetterName() }) return true

    // Bare `()Z` flag getters (trailing Z, no parameters) inside a PYMK host class.
    if (parameterTypes.isNotEmpty()) return false
    return names.any { candidate ->
        candidate.startsWith("is") || candidate.startsWith("should") || candidate.startsWith("can")
    }
}

/**
 * A real `View` subclass `setVisibility(I)V` override living in a PYMK host class, so the
 * suggestion container can be forced to `GONE`.
 */
private fun Method.isPymkVisibilitySetter(clsIsPymk: Boolean): Boolean {
    if (!clsIsPymk || implementation == null) return false
    if (name != "setVisibility" && originalClassName() != "setVisibility") return false
    if (returnType != "V") return false
    if (parameterTypes.map { it.toString() } != listOf("I")) return false
    // Only genuine View overrides; unrelated `setVisibility` helpers are left alone.
    return code().any { it.ref()?.toString() == VIEW_SET_VISIBILITY }
}

/** Forces the visibility argument to `GONE` while Hide People You May Know is enabled. */
private fun MutableMethod.injectPymkVisibilityHook(): Boolean {
    if (localRegisterCount() < 1) return false
    val visibilityRegister = parameterRegister(0)
    if (visibilityRegister < 0) return false
    val writeParam = if (visibilityRegister <= 15) {
        "move v$visibilityRegister, v0"
    } else {
        "move/16 v$visibilityRegister, v0"
    }
    addInstructionsWithLabels(
        0,
        """
        invoke-static {}, $PYMK_SWITCH_HOOK
        move-result v0
        if-eqz v0, :stock_pymk_visibility
        const/4 v0, $VIEW_GONE
        $writeParam
        """.trimIndent(),
        ExternalLabel("stock_pymk_visibility", getInstruction(0)),
    )
    return true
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
            // Hard scope: never touch obfuscated LX/... classes (MobileConfig, fragments, ...).
            if (!cls.isInPymkPackage()) continue
            val clsIsPymk = cls.isPymkHost()

            for (method in cls.methods) {
                if (method.implementation == null) continue

                val hasPymkString = method.allStrings(tables).any { it.isPymkIdentifier() }
                val flag = method.isSafePymkFlag(clsIsPymk, hasPymkString)
                val visibility = !flag && method.isPymkVisibilitySetter(clsIsPymk)

                // Every hook requires PYMK evidence, so unrelated methods are never touched.
                if (!flag && !visibility) continue

                val mutable = mutableClassDefByOrNull(cls.type)?.methods?.firstOrNull {
                    it.name == method.name
                        && it.parameterTypes == method.parameterTypes
                        && it.returnType == method.returnType
                } ?: continue

                if (flag) {
                    if (!mutable.canInjectSwitch()) {
                        messengerLog.warning(
                            "Skipped People You May Know switch on ${method.hookId()}: insufficient scratch registers",
                        )
                        continue
                    }
                    val switched = try {
                        mutable.injectSwitch(PYMK_SWITCH_HOOK)
                        true
                    } catch (e: PatchException) {
                        messengerLog.warning(
                            "Skipped People You May Know switch on ${method.hookId()}: ${e.message}",
                        )
                        false
                    }
                    if (switched) hookedCount++
                } else {
                    val hidden = try {
                        mutable.injectPymkVisibilityHook()
                    } catch (e: PatchException) {
                        messengerLog.warning(
                            "Skipped People You May Know visibility hook on ${method.hookId()}: ${e.message}",
                        )
                        false
                    }
                    if (hidden) {
                        hookedCount++
                    } else {
                        messengerLog.warning(
                            "Skipped People You May Know visibility hook on ${method.hookId()}: no scratch register",
                        )
                    }
                }
            }
        }

        if (hookedCount > 0) {
            enableMessengerStatus("hidePeopleYouMayKnow")
        } else {
            messengerLog.warning("No Messenger People You May Know hooks matched this APK build.")
        }
    }
}
