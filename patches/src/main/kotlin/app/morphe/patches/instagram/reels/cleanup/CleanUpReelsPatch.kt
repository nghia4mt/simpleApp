package app.morphe.patches.instagram.reels.cleanup

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_EXTENSION_PACKAGE
import app.morphe.patches.instagram.shared.enableInstagramStatus
import app.morphe.patches.instagram.shared.fieldRef
import app.morphe.patches.instagram.shared.instagramLog
import app.morphe.patches.instagram.shared.invokeRegisters
import app.morphe.patches.instagram.shared.jumpTargets
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.localRegisterCount
import app.morphe.patches.instagram.shared.methodRef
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
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val PATCH_NAME = "Clean up Reels"
private const val REEL_CLEANUP_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/reels/ReelCleanup;"
private const val HIDE_FOLLOW_BUTTON = "$REEL_CLEANUP_CLASS->hideFollowButton()Z"
private const val HIDE_PROMO_PILLS = "$REEL_CLEANUP_CLASS->hidePromoPills()Z"
private const val HIDE_CAMERA_BUTTON = "$REEL_CLEANUP_CLASS->hideCameraButton()Z"
private const val HIDE_SOCIAL_OVERLAYS = "$REEL_CLEANUP_CLASS->hideSocialOverlays()Z"

private const val AUTHOR_INFO_ANCHOR = "clips_author_info_component"
private const val CAMERA_BUTTON_ID = 0x7f0b0c8e
private const val VIEW_TYPE = "Landroid/view/View;"

private val PURGE_MARKER_REGEX = Regex("""^android_purge_[^_]+_[^_]+_(.+)$""")

private data class ComponentTarget(
    val marker: String,
    val hook: String,
    val stringAnchor: String? = null,
    val literalAnchor: Long? = null,
)

private val COMPONENT_TARGETS = listOf(
    ComponentTarget("ClipsFollowButtonComponent_render", HIDE_FOLLOW_BUTTON, literalAnchor = 0x8111c200006663L),
    ComponentTarget("SubscriptionCtaButtonComponent_render", HIDE_FOLLOW_BUTTON),
    ComponentTarget("ClipsBaselAttributionPillComponent_render", HIDE_PROMO_PILLS, stringAnchor = "ClipsBaselAttributionPillComponent"),
    ComponentTarget("ClipsBaselCreativeToolAttributionPillComponent_render", HIDE_PROMO_PILLS, stringAnchor = "ClipsBaselCreativeToolAttributionPillComponent"),
    ComponentTarget("ClipsBaselPlatformizedCreativeToolAttributionComponent_render", HIDE_PROMO_PILLS, stringAnchor = "ClipsBaselPlatformizedCreativeToolAttributionPillComponent"),
    ComponentTarget("StoriesTemplatePillComponent_render", HIDE_PROMO_PILLS, stringAnchor = "STORIES_TEMPLATE_PILL"),
    ComponentTarget("ClipsMetaAiPillComponent_render", HIDE_PROMO_PILLS, literalAnchor = 0x7f0802f9L),
    ComponentTarget("ClipsWearablesAttributionBlackToGradientPillComponent_render", HIDE_PROMO_PILLS),
    ComponentTarget("ClipsWearablesAttributionRimLightInnerPillComponent_render", HIDE_PROMO_PILLS),
    ComponentTarget("ClipsWearablesAttributionSemiTransparentPillComponent_render", HIDE_PROMO_PILLS, stringAnchor = "ClipsWearablesAttributionSemiTransparentPillComponent"),
    ComponentTarget("ClipsContentDeepDiveComponent_render", HIDE_PROMO_PILLS, stringAnchor = "content_deep_dive_icon"),
    ComponentTarget("ProductTagCTAComponent_render", HIDE_PROMO_PILLS, stringAnchor = "product_tag_cta_component"),
    ComponentTarget("RelatedAdsPivotCTAComponent_render", HIDE_PROMO_PILLS, stringAnchor = "Shop with Muse"),
    ComponentTarget("ShopLensCtaComponent_render", HIDE_PROMO_PILLS, stringAnchor = "ShopLensCta"),
    ComponentTarget("ShopLensBarCtaComponent_render", HIDE_PROMO_PILLS, stringAnchor = "ShopNowCardCta"),
    ComponentTarget("ShopLensPausePillComponent_render", HIDE_PROMO_PILLS, stringAnchor = "ShopLensPausePill"),
    ComponentTarget("PollCTAComponent_render", HIDE_PROMO_PILLS, literalAnchor = 0x7f11034cL),
    ComponentTarget("ClipsFriendlyViewerComponent_render", HIDE_SOCIAL_OVERLAYS, stringAnchor = "clips_friendly_viewer_component"),
    ComponentTarget("ClipsInlineCommentSocialContextComponent_render", HIDE_SOCIAL_OVERLAYS, stringAnchor = "clips_inline_comment_text_component"),
)

private fun Method.isRedexStringPool(): Boolean =
    AccessFlags.STATIC.isSet(accessFlags) &&
        returnType == "Ljava/lang/String;" &&
        parameterTypes.map(CharSequence::toString) == listOf("I")

private fun Method.purgeMarkers(): List<String> =
    readOnlyInstructions().mapNotNull { insn ->
        if (insn.opcode != Opcode.CONST_STRING && insn.opcode != Opcode.CONST_STRING_JUMBO) return@mapNotNull null
        val s = (insn.ref() as? StringReference)?.string ?: return@mapNotNull null
        if (!s.startsWith("android_purge_")) null else PURGE_MARKER_REGEX.find(s)?.groupValues?.get(1)
    }

private fun Method.loadsWideOrNarrowLiteral(value: Long): Boolean =
    readOnlyInstructions().any { (it as? WideLiteralInstruction)?.wideLiteral == value }

private fun Method.loadsIntConstant(value: Int): Boolean =
    readOnlyInstructions().any {
        it.opcode in setOf(Opcode.CONST, Opcode.CONST_16, Opcode.CONST_HIGH16, Opcode.CONST_4) &&
            (it as NarrowLiteralInstruction).narrowLiteral == value
    }

private fun Method.methodKey(): String =
    "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

private fun BytecodePatchContext.findCameraButtonBuilder(): Method {
    val matches = mutableListOf<Method>()
    classDefForEachReferencing(types = listOf(VIEW_TYPE)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        for (method in cls.methods) {
            if (AccessFlags.STATIC.isSet(method.accessFlags) ||
                method.returnType != "V" ||
                method.parameterTypes.isNotEmpty()
            ) {
                continue
            }
            if (method.loadsIntConstant(CAMERA_BUTTON_ID) &&
                method.readOnlyInstructions().any { insn ->
                    insn.opcode == Opcode.IPUT_OBJECT &&
                        insn.fieldRef()?.let { it.definingClass == cls.type && it.type == VIEW_TYPE } == true
                }
            ) {
                matches += method
            }
        }
    }
    return matches.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: expected one camera button builder ($CAMERA_BUTTON_ID), found ${matches.size}")
}

private fun BytecodePatchContext.applyReelsCleanupHooks() {
    val wantedMarkers = COMPONENT_TARGETS.mapTo(HashSet()) { it.marker }
    val byMarker = mutableMapOf<String, MutableList<Method>>()

    @Suppress("DEPRECATION")
    classDefForEach { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEach
        for (method in cls.methods) {
            if (method.implementation == null || method.isRedexStringPool()) continue
            val found = method.purgeMarkers()
            for (marker in found) {
                if (marker in wantedMarkers) {
                    byMarker.getOrPut(marker) { mutableListOf() } += method
                }
            }
        }
    }

    val markerShapes = byMarker.values
        .flatten()
        .filter { !AccessFlags.STATIC.isSet(it.accessFlags) && it.parameterTypes.size == 1 }
        .map { it.parameterTypes.single().toString() to it.returnType }
        .toSet()

    val (scopeType, componentType) = markerShapes.singleOrNull()
        ?: throw PatchException("$PATCH_NAME: could not infer unique Litho render shape from markers: $markerShapes")

    fun Method.isLithoRender(): Boolean =
        !AccessFlags.STATIC.isSet(accessFlags) &&
            implementation != null &&
            parameterTypes.size == 1 &&
            parameterTypes.single().toString() == scopeType &&
            returnType == componentType

    val redexPools: Map<String, Map<Int, String>> by lazy {
        val wantedStrings = COMPONENT_TARGETS.mapNotNull { it.stringAnchor }.toSet() + AUTHOR_INFO_ANCHOR
        buildMap {
            classDefForEachReferencing(strings = wantedStrings) { cls ->
                for (method in cls.methods) {
                    if (!method.isRedexStringPool()) continue
                    val code = method.readOnlyInstructions()
                    val addresses = code.runningFold(0) { acc, insn -> acc + insn.codeUnits }
                    val indexAt = code.indices.associateBy { addresses[it] }
                    val map = mutableMapOf<Int, String>()
                    code.forEachIndexed { swIdx, insn ->
                        if (insn.opcode != Opcode.PACKED_SWITCH && insn.opcode != Opcode.SPARSE_SWITCH) return@forEachIndexed
                        val payloadIdx = indexAt[addresses[swIdx] + (insn as OffsetInstruction).codeOffset] ?: return@forEachIndexed
                        val payload = code.getOrNull(payloadIdx) as? SwitchPayload ?: return@forEachIndexed
                        for (elem in payload.switchElements) {
                            val targetIdx = indexAt[addresses[swIdx] + elem.offset] ?: continue
                            val load = code.getOrNull(targetIdx) ?: continue
                            if (load.opcode == Opcode.CONST_STRING || load.opcode == Opcode.CONST_STRING_JUMBO) {
                                val str = (load.ref() as? StringReference)?.string ?: continue
                                if (str in wantedStrings) {
                                    map[elem.key] = str
                                }
                            }
                        }
                    }
                    if (map.isNotEmpty()) {
                        put(method.methodKey(), map)
                    }
                }
            }
        }
    }

    fun Method.loadsStringDirectOrPooled(value: String): Boolean {
        if (loadsString(value)) return true
        if (redexPools.isEmpty()) return false
        val code = readOnlyInstructions()
        val addresses by lazy { code.runningFold(0) { acc, insn -> acc + insn.codeUnits } }
        val callAt by lazy {
            code.indices
                .filter { code[it].opcode == Opcode.INVOKE_STATIC }
                .associateBy { addresses[it] }
        }
        for (idx in code.indices) {
            val insn = code[idx]
            if (insn.opcode != Opcode.INVOKE_STATIC) continue
            val call = insn.methodRef() ?: continue
            val table = redexPools["${call.definingClass}->${call.name}(${call.parameterTypes.joinToString("")})${call.returnType}"]
                ?: continue
            val callReg = insn.invokeRegisters().singleOrNull() ?: continue
            val prev = code.getOrNull(idx - 1) as? NarrowLiteralInstruction
            if (prev != null && (prev as OneRegisterInstruction).registerA == callReg && table[prev.narrowLiteral] == value) {
                return true
            }
        }
        for (idx in code.indices) {
            val op = code[idx].opcode
            if (op != Opcode.GOTO && op != Opcode.GOTO_16 && op != Opcode.GOTO_32) continue
            val targetIdx = callAt[addresses[idx] + (code[idx] as OffsetInstruction).codeOffset] ?: continue
            val call = code[targetIdx].methodRef() ?: continue
            val table = redexPools["${call.definingClass}->${call.name}(${call.parameterTypes.joinToString("")})${call.returnType}"]
                ?: continue
            val callReg = code[targetIdx].invokeRegisters().singleOrNull() ?: continue
            val prev = code.getOrNull(idx - 1) as? NarrowLiteralInstruction
            if (prev != null && (prev as OneRegisterInstruction).registerA == callReg && table[prev.narrowLiteral] == value) {
                return true
            }
        }
        return false
    }

    fun findRendersByString(value: String): List<Method> {
        val out = mutableListOf<Method>()
        classDefForEachReferencing(strings = listOf(value)) { cls ->
            if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
            cls.methods.filterTo(out) { it.isLithoRender() && it.loadsStringDirectOrPooled(value) }
        }
        val poolClasses = redexPools.entries
            .filter { value in it.value.values }
            .map { it.key.substringBefore("->") }
            .distinct()
        if (poolClasses.isNotEmpty()) {
            classDefForEachReferencing(types = poolClasses) { cls ->
                if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
                cls.methods.filterTo(out) { it.isLithoRender() && it.loadsStringDirectOrPooled(value) }
            }
        }
        return out.distinctBy { it.methodKey() }
    }

    fun findRendersByLiteral(value: Long): List<Method> {
        val direct = mutableListOf<Method>()
        val staticHolders = mutableListOf<Method>()
        @Suppress("DEPRECATION")
        classDefForEach { cls ->
            if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEach
            for (method in cls.methods) {
                if (method.implementation == null || !method.loadsWideOrNarrowLiteral(value)) continue
                if (method.isLithoRender()) {
                    direct += method
                } else if (AccessFlags.STATIC.isSet(method.accessFlags)) {
                    staticHolders += method
                }
            }
        }
        if (direct.isNotEmpty()) return direct
        return staticHolders.flatMap { helper ->
            val cls = classDefByOrNull(helper.definingClass) ?: return@flatMap emptyList()
            cls.methods.filter { render ->
                render.isLithoRender() && render.readOnlyInstructions().any { insn ->
                    val call = insn.methodRef() ?: return@any false
                    call.definingClass == helper.definingClass &&
                        call.name == helper.name &&
                        call.returnType == helper.returnType &&
                        call.parameterTypes.map(CharSequence::toString) == helper.parameterTypes.map(CharSequence::toString)
                }
            }
        }.distinctBy { it.methodKey() }
    }

    fun findSubscriptionRenders(): List<Method> {
        val authorRender = findRendersByString(AUTHOR_INFO_ANCHOR).singleOrNull()
            ?: throw PatchException("$PATCH_NAME: expected one author info render ($AUTHOR_INFO_ANCHOR)")
        val authorClass = classDefByOrNull(authorRender.definingClass)
            ?: throw PatchException("$PATCH_NAME: missing author info class ${authorRender.definingClass}")
        return authorClass.methods
            .filter { m ->
                !AccessFlags.STATIC.isSet(m.accessFlags) &&
                    !m.isLithoRender() &&
                    m.returnType.startsWith("L") &&
                    m.readOnlyInstructions().any {
                        it.opcode == Opcode.NEW_INSTANCE && (it.ref() as? TypeReference)?.type == m.returnType
                    }
            }
            .map { it.returnType }
            .distinct()
            .flatMap { type -> classDefByOrNull(type)?.methods?.filter { it.isLithoRender() }.orEmpty() }
    }

    val resolvedComponents = mutableListOf<Pair<Method, String>>()
    for (target in COMPONENT_TARGETS) {
        val direct = byMarker[target.marker].orEmpty().filter { it.isLithoRender() }
        val resolved = when {
            direct.size == 1 -> direct.single()
            direct.size > 1 -> throw PatchException("$PATCH_NAME: multiple methods hold marker ${target.marker}")
            target.marker == "SubscriptionCtaButtonComponent_render" -> {
                findSubscriptionRenders().singleOrNull()
                    ?: throw PatchException("$PATCH_NAME: could not resolve ${target.marker} via $AUTHOR_INFO_ANCHOR")
            }
            target.stringAnchor != null -> {
                findRendersByString(target.stringAnchor).singleOrNull()
                    ?: throw PatchException("$PATCH_NAME: expected one render for ${target.marker} (${target.stringAnchor})")
            }
            target.literalAnchor != null -> {
                findRendersByLiteral(target.literalAnchor).singleOrNull()
                    ?: throw PatchException("$PATCH_NAME: expected one render for ${target.marker} (0x${target.literalAnchor.toString(16)})")
            }
            else -> throw PatchException("$PATCH_NAME: missing purge marker ${target.marker}")
        }
        resolvedComponents += resolved to target.hook
    }

    val cameraBuilder = findCameraButtonBuilder()

    // Validate every target before mutating any bytecode
    val distinctComponents = resolvedComponents.distinctBy { it.first.methodKey() }
    for ((method, _) in distinctComponents) {
        if (0 in method.jumpTargets()) {
            throw PatchException("$PATCH_NAME: jump lands at index 0 of ${method.methodKey()}")
        }
        if (method.localRegisterCount() < 1) {
            throw PatchException("$PATCH_NAME: ${method.methodKey()} needs >= 1 local register")
        }
    }
    if (0 in cameraBuilder.jumpTargets()) {
        throw PatchException("$PATCH_NAME: jump lands at index 0 of ${cameraBuilder.methodKey()}")
    }
    if (cameraBuilder.localRegisterCount() < 1) {
        throw PatchException("$PATCH_NAME: ${cameraBuilder.methodKey()} needs >= 1 local register")
    }

    // Apply component render guards
    for ((method, hookCall) in distinctComponents) {
        val mutable = method.mutableCopy(this)
        mutable.addInstructionsWithLabels(
            0,
            """
                invoke-static {}, $hookCall
                move-result v0
                if-eqz v0, :stock_render
                const/4 v0, 0x0
                return-object v0
            """.trimIndent(),
            ExternalLabel("stock_render", mutable.getInstruction(0)),
        )
    }

    // Apply camera button guard
    val mutableCamera = cameraBuilder.mutableCopy(this)
    mutableCamera.addInstructionsWithLabels(
        0,
        """
            invoke-static {}, $HIDE_CAMERA_BUTTON
            move-result v0
            if-eqz v0, :stock_camera
            return-void
        """.trimIndent(),
        ExternalLabel("stock_camera", mutableCamera.getInstruction(0)),
    )

    instagramLog.info("$PATCH_NAME: hooked ${distinctComponents.size} Reels components and 1 camera button builder")
}

@Suppress("unused")
val cleanUpReelsPatch = patch(
    name = PATCH_NAME,
    description = "Hides Reels viewer clutter including Follow/Subscribe buttons, Meta AI and template/shop promo pills, " +
        "social overlays, and the standalone top-bar camera button.",
    default = true,
) {
    dependsOn(instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    executeBytecode {
        requireInstagramStatus("cleanUpReels")
        applyReelsCleanupHooks()
        enableInstagramStatus("cleanUpReels")
    }
}
