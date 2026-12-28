package app.morphe.patches.instagram.stories.strangers

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.patch
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_EXTENSION_PACKAGE
import app.morphe.patches.instagram.shared.INSTAGRAM_HOOKS_CLASS
import app.morphe.patches.instagram.shared.enableInstagramStatus
import app.morphe.patches.instagram.shared.instagramLog
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.mutableCopy
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.ref
import app.morphe.patches.instagram.shared.requireInstagramStatus
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.classDefForEachReferencing
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH_NAME = "Hide stranger stories"
private const val OBJECT_TYPE = "Ljava/lang/Object;"
private const val STRING_TYPE = "Ljava/lang/String;"
private const val LIST_TYPE = "Ljava/util/List;"
private const val USER_SESSION_TYPE = "Lcom/instagram/common/session/UserSession;"
private const val ADD_TO_STORY_ID = "add_to_story"
private const val TRAY_UPDATE_MARKER = "BaseReelTrayAdapter.updateReelViewModels"

private const val STRANGER_STORIES_FILTER_CLASS =
    "$INSTAGRAM_EXTENSION_PACKAGE/stories/StrangerStoriesFilter;"
private const val FILTER_STRANGER_STORIES =
    "$INSTAGRAM_HOOKS_CLASS->filterStrangerStories($LIST_TYPE$OBJECT_TYPE)$LIST_TYPE"

private val TRAY_PARAM_TYPES = listOf(LIST_TYPE, USER_SESSION_TYPE)

private fun BytecodePatchContext.findEnumClasses(
    strings: List<String>,
): List<String> {
    val matches = mutableListOf<String>()
    classDefForEachReferencing(strings = strings) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        if (!AccessFlags.ENUM.isSet(cls.accessFlags)) return@classDefForEachReferencing
        if (cls.methods.any { it.name == "<clinit>" && strings.all(it::loadsString) }) {
            matches += cls.type
        }
    }
    return matches
}

private fun BytecodePatchContext.findTrayUpdateMethodSignature(): String {
    val matches = mutableListOf<Method>()
    classDefForEachReferencing(strings = listOf(TRAY_UPDATE_MARKER)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        cls.methods.filterTo(matches) { method ->
            method.returnType == "V" &&
                method.parameterTypes.map(CharSequence::toString) == TRAY_PARAM_TYPES &&
                method.loadsString(TRAY_UPDATE_MARKER)
        }
    }
    val anchor = matches.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one $TRAY_UPDATE_MARKER method, found ${matches.size}")
    return anchor.name
}

private fun BytecodePatchContext.findReelClass(trayAnchor: Method): ClassDef {
    val candidateTypes = trayAnchor.readOnlyInstructions()
        .asSequence()
        .filter { it.opcode == Opcode.CHECK_CAST }
        .mapNotNull { (it.ref() as? TypeReference)?.type }
        .distinct()
        .mapNotNull { classDefByOrNull(it) }
        .filter { cls ->
            cls.methods.any { it.name == "getId" && it.parameterTypes.isEmpty() && it.returnType == STRING_TYPE } &&
                cls.methods.any {
                    it.parameterTypes.map(CharSequence::toString) == listOf(USER_SESSION_TYPE) &&
                        it.returnType == "Z" &&
                        it.loadsString(ADD_TO_STORY_ID)
                }
        }
        .toList()
    return candidateTypes.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one Reel class from tray adapter, found ${candidateTypes.size}")
}

private fun BytecodePatchContext.findUserIdAccessor(
    reelClass: ClassDef,
    followStatusGetter: Method,
): Pair<Method, Method> {
    val ownerTypes = followStatusGetter.readOnlyInstructions()
        .asSequence()
        .filter { it.opcode == Opcode.INVOKE_INTERFACE }
        .mapNotNull { it.ref() as? MethodReference }
        .filter { it.parameterTypes.isEmpty() && it.returnType.startsWith("LX/") }
        .map { it.returnType }
        .distinct()
        .toList()
    val ownerType = ownerTypes.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one owner User type from ${followStatusGetter.name}, found $ownerTypes")

    val ownerGetter = reelClass.methods.singleOrNull {
        !AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.isEmpty() &&
            it.returnType == ownerType
    } ?: throw PatchException("$PATCH_NAME: missing owner getter on ${reelClass.type} returning $ownerType")

    val ownerClass = classDefByOrNull(ownerType)
        ?: throw PatchException("$PATCH_NAME: missing User class $ownerType")
    val toStringMethod = ownerClass.methods.firstOrNull {
        it.name == "toString" && it.parameterTypes.isEmpty() && it.returnType == STRING_TYPE
    } ?: throw PatchException("$PATCH_NAME: missing $ownerType->toString()")

    val userIdRef = toStringMethod.readOnlyInstructions()
        .asSequence()
        .filter { it.opcode == Opcode.INVOKE_VIRTUAL }
        .mapNotNull { it.ref() as? MethodReference }
        .firstOrNull { it.definingClass == ownerType && it.parameterTypes.isEmpty() && it.returnType == STRING_TYPE }
        ?: throw PatchException("$PATCH_NAME: $ownerType->toString() does not delegate to user ID getter")

    val userIdMethod = ownerClass.methods.firstOrNull {
        it.name == userIdRef.name && it.parameterTypes.isEmpty() && it.returnType == STRING_TYPE
    } ?: throw PatchException("$PATCH_NAME: missing $ownerType->${userIdRef.name}()$STRING_TYPE")

    return ownerGetter to userIdMethod
}

private fun BytecodePatchContext.replaceFilterMethod(
    name: String,
    smali: String,
) {
    val filterClass = classDefByOrNull(STRANGER_STORIES_FILTER_CLASS)
        ?: throw PatchException("$PATCH_NAME: missing $STRANGER_STORIES_FILTER_CLASS")
    val stub = filterClass.methods.firstOrNull { it.name == name }
        ?: throw PatchException("$PATCH_NAME: missing $STRANGER_STORIES_FILTER_CLASS->$name")
    val mutable = stub.mutableCopy(this)
    val impl = mutable.implementation
        ?: throw PatchException("$PATCH_NAME: $name has no implementation")
    if (impl.registerCount < 2) {
        throw PatchException("$PATCH_NAME: $name requires a dedicated scratch register")
    }
    while (impl.instructions.isNotEmpty()) {
        mutable.removeInstruction(0)
    }
    val argReg = impl.registerCount - 1
    mutable.addInstructions(0, smali.replace("p0", "v$argReg"))
}

private fun BytecodePatchContext.wireFilterBridges(
    reelClass: ClassDef,
    reelTypeField: Field,
    followStatusGetter: Method,
    ownerGetter: Method,
    userIdMethod: Method,
) {
    val reelType = reelClass.type
    val ownerType = ownerGetter.returnType

    replaceFilterMethod(
        "readReelId",
        """
            instance-of v0, p0, $reelType
            if-eqz v0, :not_reel
            check-cast p0, $reelType
            invoke-virtual { p0 }, $reelType->getId()$STRING_TYPE
            move-result-object v0
            return-object v0
            :not_reel
            const/4 v0, 0x0
            return-object v0
        """.trimIndent(),
    )

    replaceFilterMethod(
        "readReelType",
        """
            instance-of v0, p0, $reelType
            if-eqz v0, :not_reel
            check-cast p0, $reelType
            iget-object v0, p0, $reelType->${reelTypeField.name}:${reelTypeField.type}
            return-object v0
            :not_reel
            const/4 v0, 0x0
            return-object v0
        """.trimIndent(),
    )

    replaceFilterMethod(
        "readReelFollowStatus",
        """
            instance-of v0, p0, $reelType
            if-eqz v0, :not_reel
            check-cast p0, $reelType
            invoke-virtual { p0 }, $reelType->${followStatusGetter.name}()${followStatusGetter.returnType}
            move-result-object v0
            return-object v0
            :not_reel
            const/4 v0, 0x0
            return-object v0
        """.trimIndent(),
    )

    replaceFilterMethod(
        "readReelOwnerId",
        """
            instance-of v0, p0, $reelType
            if-eqz v0, :none
            check-cast p0, $reelType
            invoke-virtual { p0 }, $reelType->${ownerGetter.name}()$ownerType
            move-result-object v0
            if-eqz v0, :none
            invoke-virtual { v0 }, $ownerType->${userIdMethod.name}()$STRING_TYPE
            move-result-object v0
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """.trimIndent(),
    )

    replaceFilterMethod(
        "readSessionUserId",
        """
            instance-of v0, p0, $USER_SESSION_TYPE
            if-eqz v0, :none
            check-cast p0, $USER_SESSION_TYPE
            invoke-virtual { p0 }, $USER_SESSION_TYPE->getUserId()$STRING_TYPE
            move-result-object v0
            return-object v0
            :none
            const/4 v0, 0x0
            return-object v0
        """.trimIndent(),
    )
}

@Suppress("unused")
val hideStrangerStoriesPatch = patch(
    name = PATCH_NAME,
    description = "Hides story-tray entries from accounts you do not follow while retaining your own and followed accounts' stories.",
    default = false,
) {
    compatibleWith(*AppCompatibilities.instagram())
    dependsOn(instagramExtensionPatch)

    executeBytecode {
        requireInstagramStatus("hideStrangerStories")

        val trayMethodName = findTrayUpdateMethodSignature()
        val trayAnchor = run {
            val found = mutableListOf<Method>()
            classDefForEachReferencing(strings = listOf(TRAY_UPDATE_MARKER)) { cls ->
                if (!cls.type.startsWith(EXTENSION_ROOT)) {
                    cls.methods.filterTo(found) {
                        it.name == trayMethodName &&
                            it.returnType == "V" &&
                            it.parameterTypes.map(CharSequence::toString) == TRAY_PARAM_TYPES
                    }
                }
            }
            found.single()
        }

        val reelClass = findReelClass(trayAnchor)
        val followStatusEnums = findEnumClasses(
            listOf("FollowStatusFollowing", "FollowStatusNotFollowing", "FollowStatusRequested"),
        )
        val reelTypeEnums = findEnumClasses(
            listOf("ReelType_unspecified", "USER_REEL", "SUGGESTED_USER_REEL", "SUGGESTED_CREATOR_REEL"),
        )

        val followStatusGetter = reelClass.methods.singleOrNull {
            !AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.parameterTypes.isEmpty() &&
                it.returnType in followStatusEnums
        } ?: throw PatchException("$PATCH_NAME: missing FollowStatus getter on ${reelClass.type}")

        val reelTypeField = reelClass.fields.singleOrNull {
            !AccessFlags.STATIC.isSet(it.accessFlags) && it.type in reelTypeEnums
        } ?: throw PatchException("$PATCH_NAME: missing ReelType field on ${reelClass.type}")

        val (ownerGetter, userIdMethod) = findUserIdAccessor(reelClass, followStatusGetter)

        wireFilterBridges(reelClass, reelTypeField, followStatusGetter, ownerGetter, userIdMethod)

        val trayImplementations = mutableListOf<Method>()
        classDefForEach { cls ->
            if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEach
            cls.methods.forEach { method ->
                if (!AccessFlags.ABSTRACT.isSet(method.accessFlags) &&
                    !AccessFlags.STATIC.isSet(method.accessFlags) &&
                    method.name == trayMethodName &&
                    method.returnType == "V" &&
                    method.parameterTypes.map(CharSequence::toString) == TRAY_PARAM_TYPES
                ) {
                    val insns = method.readOnlyInstructions()
                    // Skip 1-instruction no-op stubs (e.g. empty listeners implementing the same interface).
                    if (insns.size > 1) {
                        trayImplementations += method
                    }
                }
            }
        }
        if (trayImplementations.isEmpty()) {
            throw PatchException("$PATCH_NAME: no non-trivial story tray update methods matched '$trayMethodName'")
        }

        for (method in trayImplementations) {
            val mutable = method.mutableCopy(this)
            val impl = mutable.implementation
                ?: throw PatchException("$PATCH_NAME: ${method.definingClass}->${method.name} has no body")
            // Parameters are (this=p0, reels=p1, userSession=p2) in the top 3 registers.
            val totalRegs = impl.registerCount
            val listReg = totalRegs - 2
            val sessionReg = totalRegs - 1
            mutable.addInstructions(
                0,
                """
                    invoke-static/range { v$listReg .. v$sessionReg }, $FILTER_STRANGER_STORIES
                    move-result-object v$listReg
                """.trimIndent(),
            )
        }

        enableInstagramStatus("hideStrangerStories")
        instagramLog.info(
            "[$PATCH_NAME] hooked ${trayImplementations.size} story tray updater(s) for reel type ${reelClass.type}",
        )
    }
}
