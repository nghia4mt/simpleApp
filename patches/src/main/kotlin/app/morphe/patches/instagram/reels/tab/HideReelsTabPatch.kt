package app.morphe.patches.instagram.reels.tab

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_EXTENSION_PACKAGE
import app.morphe.patches.instagram.shared.enableInstagramStatus
import app.morphe.patches.instagram.shared.instagramLog
import app.morphe.patches.instagram.shared.jumpTargets
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.localRegisterCount
import app.morphe.patches.instagram.shared.methodRef
import app.morphe.patches.instagram.shared.mutableCopy
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.requireInstagramStatus
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.classDefForEachReferencing
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val PATCH_NAME = "Hide the Reels tab"
private const val REELS_TAB_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/reels/ReelsTab;"
private const val FILTER_TABS = "$REELS_TAB_CLASS->filterTabs(Ljava/util/List;)Ljava/util/List;"
private const val REDIRECT_TAB = "$REELS_TAB_CLASS->redirectTab(Ljava/lang/Object;)Ljava/lang/Object;"

private const val USER_SESSION_TYPE = "Lcom/instagram/common/session/UserSession;"
private const val TAB_HOST_STATE = "MainTabControllerImpl.BUNDLE_KEY_IS_CURRENT_TAB_LOADED"
private const val TAB_SWITCH_REPORT = "feed_viewpager_view_not_found"
private const val TAB_UPDATED_LOG = "MainTabControllerImpl.onTabUpdated: "
private const val REELS_MODULE = "clips_viewer_clips_tab"

private fun BytecodePatchContext.findIgTabEnumType(): String {
    val matches = mutableListOf<String>()
    classDefForEachReferencing(strings = listOf("FEED", "CLIPS", REELS_MODULE)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        if (!AccessFlags.ENUM.isSet(cls.accessFlags) || cls.superclass != "Ljava/lang/Enum;") {
            return@classDefForEachReferencing
        }
        val clinit = cls.methods.firstOrNull { it.name == "<clinit>" } ?: return@classDefForEachReferencing
        if (clinit.loadsString("FEED") && clinit.loadsString("CLIPS") && clinit.loadsString(REELS_MODULE)) {
            matches += cls.type
        }
    }
    return matches.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one IgTab enum class, found ${matches.size}")
}

private fun BytecodePatchContext.findTabHostClass(): ClassDef {
    val matches = mutableListOf<ClassDef>()
    classDefForEachReferencing(strings = listOf(TAB_HOST_STATE, TAB_SWITCH_REPORT)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        val hasState = cls.methods.any { it.loadsString(TAB_HOST_STATE) }
        val hasReport = cls.methods.any { it.loadsString(TAB_SWITCH_REPORT) }
        if (hasState && hasReport) {
            matches += cls
        }
    }
    return matches.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one MainTabController class, found ${matches.size}")
}

private fun wrapObjectReturns(
    method: MutableMethod,
    buildHook: (Int) -> Pair<String, String>,
) {
    val instructions = method.implementation?.instructions?.toList()
        ?: throw PatchException("$PATCH_NAME: ${method.definingClass}->${method.name} has no implementation")
    var wrapped = 0
    for (index in instructions.indices.reversed()) {
        val insn = instructions[index]
        if (insn.opcode != Opcode.RETURN_OBJECT) continue
        val reg = (insn as OneRegisterInstruction).registerA
        val (first, rest) = buildHook(reg)
        method.replaceInstruction(index, first)
        method.addInstructions(index + 1, rest)
        wrapped++
    }
    if (wrapped == 0) {
        throw PatchException("$PATCH_NAME: no return-object found in ${method.definingClass}->${method.name}")
    }
}

private fun wrapListReturns(method: MutableMethod) =
    wrapObjectReturns(method) { reg ->
        "invoke-static/range { v$reg .. v$reg }, $FILTER_TABS" to """
            move-result-object v$reg
            return-object v$reg
        """.trimIndent()
    }

private fun wrapTabReturns(method: MutableMethod, igTabType: String) =
    wrapObjectReturns(method) { reg ->
        "invoke-static/range { v$reg .. v$reg }, $REDIRECT_TAB" to """
            move-result-object v$reg
            check-cast v$reg, $igTabType
            return-object v$reg
        """.trimIndent()
    }

private fun injectTabRedirectAtEntry(method: MutableMethod, igTabType: String) {
    method.addInstructions(
        0,
        """
            invoke-static/range { p1 .. p1 }, $REDIRECT_TAB
            move-result-object v0
            check-cast v0, $igTabType
            move-object/from16 p1, v0
        """.trimIndent(),
    )
}

@Suppress("unused")
val hideReelsTabPatch = patch(
    name = PATCH_NAME,
    description = "Hides the Reels tab from the bottom navigation bar and redirects Reels tab starts to Home.",
    default = true,
) {
    dependsOn(instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    executeBytecode {
        requireInstagramStatus("hideReelsTab")

        val igTabType = findIgTabEnumType()
        val tabHostClass = findTabHostClass()

        val factoryCall = tabHostClass.methods
            .filter { it.name == "<init>" }
            .flatMap { it.readOnlyInstructions() }
            .mapNotNull { it.methodRef() }
            .filter {
                it.returnType == "Ljava/util/List;" &&
                    it.parameterTypes.map(CharSequence::toString) == listOf(USER_SESSION_TYPE, "Z")
            }
            .distinctBy { "${it.definingClass}->${it.name}" }
            .singleOrNull()
            ?: throw PatchException("$PATCH_NAME: expected one tab list builder call in ${tabHostClass.type}")

        val factoryClass = classDefBy(factoryCall.definingClass)
        val tabListMethod = factoryClass.methods.singleOrNull {
            it.name == factoryCall.name &&
                it.returnType == "Ljava/util/List;" &&
                it.parameterTypes.map(CharSequence::toString) == listOf(USER_SESSION_TYPE, "Z")
        } ?: throw PatchException("$PATCH_NAME: missing tab list builder ${factoryCall.definingClass}->${factoryCall.name}")

        val defaultTabMethods = factoryClass.methods.filter {
            it.returnType == igTabType && it.implementation != null && !AccessFlags.SYNTHETIC.isSet(it.accessFlags)
        }
        if (defaultTabMethods.isEmpty()) {
            throw PatchException("$PATCH_NAME: no default-tab methods returning $igTabType in ${factoryClass.type}")
        }

        val setTabMethods = tabHostClass.methods.filter {
            !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.returnType == "V" &&
                it.parameterTypes.map(CharSequence::toString) == listOf(igTabType, "Ljava/lang/String;", "Z")
        }
        val tabUpdatedMethods = tabHostClass.methods.filter {
            !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.returnType == "V" &&
                it.parameterTypes.map(CharSequence::toString) == listOf(igTabType) &&
                it.loadsString(TAB_UPDATED_LOG)
        }
        val switchTargets = (setTabMethods + tabUpdatedMethods).distinctBy { "${it.name}${it.parameterTypes}" }
        if (switchTargets.isEmpty()) {
            throw PatchException("$PATCH_NAME: no tab switch methods found on ${tabHostClass.type}")
        }

        // Validate entry safety on all switch targets before mutating any bytecode.
        for (target in switchTargets) {
            if (0 in target.jumpTargets()) {
                throw PatchException("$PATCH_NAME: jump lands at index 0 of ${target.definingClass}->${target.name}")
            }
            if (target.localRegisterCount() < 1) {
                throw PatchException("$PATCH_NAME: ${target.definingClass}->${target.name} needs >= 1 local register")
            }
        }

        wrapListReturns(tabListMethod.mutableCopy(this))
        for (method in defaultTabMethods) {
            wrapTabReturns(method.mutableCopy(this), igTabType)
        }
        for (target in switchTargets) {
            injectTabRedirectAtEntry(target.mutableCopy(this), igTabType)
        }

        enableInstagramStatus("hideReelsTab")
        instagramLog.info(
            "$PATCH_NAME: filtered ${factoryClass.type}->${tabListMethod.name}, " +
                "${defaultTabMethods.size} default-tab resolver(s), and ${switchTargets.size} tab-switch method(s)",
        )
    }
}
