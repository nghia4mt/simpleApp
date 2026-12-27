/*
 * Adapted from SysAdminDoc/HushMessenger (GPL-3.0).
 * https://github.com/SysAdminDoc/HushMessenger
 */
package app.morphe.patches.messenger.privacy

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.messenger.misc.extension.messengerExtensionPatch
import app.morphe.patches.messenger.misc.settings.messengerSettingsPatch
import app.morphe.patches.messenger.shared.EXTENSION_PACKAGE
import app.morphe.patches.messenger.shared.FB_USER_SESSION
import app.morphe.patches.messenger.shared.IMMUTABLE_LIST
import app.morphe.patches.messenger.shared.HOOKS_CLASS
import app.morphe.patches.messenger.shared.STRING
import app.morphe.patches.messenger.shared.THREAD_KEY_TYPE
import app.morphe.patches.messenger.shared.args
import app.morphe.patches.messenger.shared.code
import app.morphe.patches.messenger.shared.enableMessengerStatus
import app.morphe.patches.messenger.shared.hookId
import app.morphe.patches.messenger.shared.jumpTargets
import app.morphe.patches.messenger.shared.localRegisterCount
import app.morphe.patches.messenger.shared.messengerClasses
import app.morphe.patches.messenger.shared.messengerLog
import app.morphe.patches.messenger.shared.parameterRegister
import app.morphe.patches.messenger.shared.ref
import app.morphe.patches.messenger.shared.stringLiterals
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

private const val CHAT_SEEN_JOB = "MARK_THREAD_AS_SEEN_JOB"
private const val CHAT_SEEN_TRACE = "broadcast_message_seen_internal"

private val MOVE_RESULTS = setOf(
    Opcode.MOVE_RESULT,
    Opcode.MOVE_RESULT_WIDE,
    Opcode.MOVE_RESULT_OBJECT,
)

private const val MARK_READ_CLASS = "$EXTENSION_PACKAGE/MarkReadButton;"
private const val MARK_READ_ADD = "$MARK_READ_CLASS->add(Ljava/util/List;Ljava/lang/Object;)V"
private const val MARK_READ_ADD_TO = "$MARK_READ_CLASS->addTo(Ljava/util/List;)Ljava/util/List;"
private const val MARK_READ_ENTER = "$MARK_READ_CLASS->enter(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"
private const val MARK_READ_CLICKED = "$MARK_READ_CLASS->clicked(Ljava/lang/Object;Landroid/view/View;)Z"
private const val MARK_READ_TAG = "$MARK_READ_CLASS->tag(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"
private const val MARK_READ_LABEL = "$MARK_READ_CLASS->label()Ljava/lang/String;"
private const val MARK_READ_VIEW_TAG = "simpleapp_mark_read_button"
private const val MARK_READ_DETAILS_TAG = "settings_button"
private const val MARK_READ_ICON = "ENVELOPE_OPEN"

private const val QR_BUTTON =
    "Lcom/facebook/messaging/payments/plugins/core/qrscannerbutton/ThreadViewTitleBarQRScannerButtonImplementation;"
private const val QR_BUTTON_TAG = "thread_view_title_bar_qr_scanner_button"
private const val CALL_REQUEST_BUTTON =
    "Lcom/facebook/messaging/rtc/plugins/threadviewbutton/callrequest/implementation/BICCallRequestButton;"
private const val CALL_REQUEST_BUTTON_TAG = "call_request_button"
private val MARK_TEMPLATES = listOf(
    QR_BUTTON to QR_BUTTON_TAG,
    CALL_REQUEST_BUTTON to CALL_REQUEST_BUTTON_TAG,
)
private const val THREAD_SCHEME = "Lcom/facebook/messaging/threadview/scheme/interfaces/ThreadViewColorScheme;"
private const val MIG_SCHEME = "Lcom/facebook/mig/scheme/interfaces/MigColorScheme;"
private const val LIST_BUILD = "Lcom/google/common/collect/ImmutableList\$Builder;->build()$IMMUTABLE_LIST"
private const val LIST_COPY = "$IMMUTABLE_LIST->copyOf(Ljava/util/Collection;)$IMMUTABLE_LIST"
private const val LIST_BUILDER = "Lcom/google/common/collect/ImmutableList\$Builder;"
private val FACTORY_RETURNS = setOf("Ljava/lang/Object;", "Ljava/lang/Iterable;", "Ljava/util/Collection;", "Ljava/util/List;", IMMUTABLE_LIST)

private fun Method.isChatSeenBroadcast(): Boolean =
    AccessFlags.STATIC.isSet(accessFlags)
        && returnType == "V"
        && parameterTypes.map { it.toString() } == listOf(FB_USER_SESSION, definingClass, STRING)
        && stringLiterals().containsAll(setOf(CHAT_SEEN_JOB, CHAT_SEEN_TRACE))

private fun resolveReadReceiptThreadFields(classes: Iterable<ClassDef>): Map<String, String> {
    val threadClass = classes.singleOrNull { it.type == THREAD_KEY_TYPE } ?: return emptyMap()
    if (!AccessFlags.FINAL.isSet(threadClass.accessFlags)) return emptyMap()
    return classes.flatMap { owner ->
        owner.methods.filter { it.isChatSeenBroadcast() }.mapNotNull { seen ->
            val field = owner.fields.singleOrNull {
                it.type == THREAD_KEY_TYPE
                    && AccessFlags.PUBLIC.isSet(it.accessFlags)
                    && AccessFlags.FINAL.isSet(it.accessFlags)
            } ?: return@mapNotNull null
            seen.hookId() to "${owner.type}->${field.name}:${field.type}"
        }
    }.toMap()
}

private data class MarkReadRecipe(
    val factory: Method,
    val factoryReturns: List<Pair<Int, Int>>,
    val sessionReg: Int,
    val threadReg: Int,
    val migReg: Int,
    val heldChat: List<String>,
    val scratch: List<Int>,
    val click: Method,
    val listenerTarget: String,
    val builder: String,
    val builderScheme: String,
    val tagField: String,
    val listenerField: String,
    val iconSource: String,
    val iconProvider: String,
    val iconCast: String?,
    val iconSetter: String,
    val icon: String,
    val listener: String,
    val listenerCase: Int,
    val spec: String,
)

private fun Method.markHeldChat(): List<String>? {
    if (AccessFlags.STATIC.isSet(accessFlags)) return null
    val reads = code()
        .filter { it.opcode == Opcode.IGET_OBJECT }
        .mapNotNull { it.ref() as? FieldReference }
        .distinctBy { "${it.definingClass}->${it.name}:${it.type}" }
    val chatTypes = listOf(FB_USER_SESSION, THREAD_KEY_TYPE, MIG_SCHEME)
    fun on(holder: FieldReference) = chatTypes.map { type ->
        reads.filter { it.definingClass == holder.type && it.type == type }
    }
    val holder = reads.filter { it.definingClass == definingClass && on(it).all { fields -> fields.size == 1 } }
        .singleOrNull() ?: return null
    return listOf("${holder.definingClass}->${holder.name}:${holder.type}") +
        on(holder).map { field -> field.single().let { "${it.definingClass}->${it.name}:${it.type}" } }
}

private fun BytecodePatchContext.hookMarkReadButton(classes: List<ClassDef>): Boolean {
    val byType = classes.associateBy { it.type }
    val template = MARK_TEMPLATES.firstNotNullOfOrNull { (templateType, templateTag) ->
        val templateClass = byType[templateType] ?: return@firstNotNullOfOrNull null
        val bar = classes.asSequence()
            .flatMap { it.methods.asSequence() }
            .firstOrNull { method ->
                templateTag in method.stringLiterals() &&
                    method.code().any { (it.ref() as? FieldReference)?.definingClass == THREAD_SCHEME }
            } ?: return@firstNotNullOfOrNull null
        Triple(templateClass, templateTag, bar)
    } ?: return false

    val (templateClass, templateTag, olderBar) = template
    val barCode = olderBar.code()
    var builder: String? = null
    var builderScheme: String? = null
    var tagField: String? = null
    var listenerField: String? = null
    var iconRead: FieldReference? = null
    var iconProvider: String? = null
    var iconCast: String? = null
    var listener: String? = null
    var listenerCase: Int? = null
    var listenerRegister = -1
    var spec: String? = null
    val strings = mutableMapOf<Int, String>()

    barCode.forEachIndexed { i, insn ->
        val ref = insn.ref()
        when {
            ref is StringReference && insn is OneRegisterInstruction -> strings[insn.registerA] = ref.string
            insn.opcode == Opcode.NEW_INSTANCE && builder == null && (i + 1 until minOf(barCode.size, i + 4)).any {
                barCode[it].opcode == Opcode.INVOKE_DIRECT && barCode[it].ref()?.toString()?.contains("-><init>($STRING)V") == true
            } -> {
                val cand = ref?.toString()
                if (cand != null && cand.startsWith("L")) builder = cand
            }
            insn.opcode == Opcode.IGET_OBJECT && ref is FieldReference && ref.definingClass == templateClass.type && ref.type != THREAD_SCHEME && ref.type != "Landroid/content/Context;" -> {
                iconRead = ref
            }
            insn.opcode == Opcode.INVOKE_STATIC && ref is MethodReference && ref.parameterTypes.size == 1 && iconRead != null && iconProvider == null -> {
                val prev = barCode.getOrNull(i - 1)
                if (prev?.opcode == Opcode.IGET_OBJECT && prev.ref()?.toString() == iconRead.toString()) {
                    val result = barCode.getOrNull(i + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction
                    val cast = barCode.getOrNull(i + 2)?.takeIf {
                        it.opcode == Opcode.CHECK_CAST && result != null && (it as OneRegisterInstruction).registerA == result.registerA
                    }?.ref()?.toString()
                    iconProvider = ref.toString()
                    iconCast = cast?.takeIf { it != ref.returnType }
                }
            }
            insn.opcode == Opcode.IPUT_OBJECT && ref is FieldReference && ref.definingClass == builder -> {
                val value = (insn as TwoRegisterInstruction).registerA
                when {
                    ref.type == MIG_SCHEME -> builderScheme = ref.toString()
                    ref.type == STRING && strings[value] == templateTag -> tagField = ref.toString()
                    value == listenerRegister -> listenerField = ref.toString()
                }
            }
            insn.opcode == Opcode.INVOKE_DIRECT && ref is MethodReference && ref.name == "<init>" -> {
                val args = insn.args()
                if (ref.parameterTypes.map { it.toString() } == listOf("Ljava/lang/Object;", "I") && args.size >= 3) {
                    listener = ref.definingClass
                    listenerRegister = args[0]
                    val defIdx = (i - 1 downTo maxOf(0, i - 12)).firstOrNull {
                        barCode[it] is NarrowLiteralInstruction
                            && (barCode[it] as OneRegisterInstruction).registerA == args[2]
                    }
                    if (defIdx != null) listenerCase = (barCode[defIdx] as NarrowLiteralInstruction).narrowLiteral
                } else if (builder != null && ref.parameterTypes.map { it.toString() } == listOf(builder)) {
                    spec = ref.definingClass
                }
            }
        }
    }

    val b = builder ?: return false
    val bs = builderScheme ?: return false
    val tf = tagField ?: return false
    val lf = listenerField ?: return false
    val ir = iconRead ?: return false
    val ip = iconProvider ?: return false
    val l = listener ?: return false
    val lc = listenerCase ?: return false
    val sp = spec ?: return false

    // 591 plugins may have no constructor of their own; fall back to the static factory that constructs it.
    val iconCreators = templateClass.methods.filter { it.name == "<init>" }.ifEmpty {
        classes.asSequence().flatMap { it.methods.asSequence() }.filter { m ->
            m.code().any { it.opcode == Opcode.NEW_INSTANCE && (it.ref() as? TypeReference)?.type == templateClass.type }
        }.toList()
    }
    val iconSource = iconCreators.flatMap { ctor ->
        val ic = ctor.code()
        (2 until ic.size).mapNotNull { k ->
            val store = ic[k].ref() as? FieldReference
            val src = ic[k - 2].ref() as? MethodReference
            if (ic[k].opcode == Opcode.IPUT_OBJECT
                && store?.name == ir.name
                && store.definingClass == templateClass.type
                && ic[k - 1].opcode == Opcode.MOVE_RESULT_OBJECT
                && ic[k - 2].opcode == Opcode.INVOKE_STATIC
                && src != null
                && src.parameterTypes.isEmpty()
                && src.returnType.startsWith("L")
            ) src.toString() else null
        }
    }.distinct().singleOrNull() ?: return false

    val providerType = iconCast ?: ip.substringAfter(")")
    val setterCandidates = classes.asSequence()
        .flatMap { it.methods.asSequence() }
        .filter { m ->
            AccessFlags.PUBLIC.isSet(m.accessFlags)
                && AccessFlags.STATIC.isSet(m.accessFlags)
                && m.returnType == "V"
                && m.parameterTypes.size == 3
                && m.parameterTypes[1].toString() == providerType
                && m.parameterTypes[2].toString() == b
                && m.code().map { it.opcode } == listOf(
                Opcode.INVOKE_VIRTUAL,
                Opcode.MOVE_RESULT,
                Opcode.IPUT,
                Opcode.RETURN_VOID,
            )
        }.toList()
    if (setterCandidates.isEmpty()) return false
    val setterSteps = setterCandidates.map { m ->
        val sc = m.code()
        "${sc[0].ref()}|${sc[2].ref()}"
    }
    if (setterSteps.distinct().size != 1) return false
    val setterMethod = setterCandidates.minBy { it.hookId() }
    val iconType = setterMethod.parameterTypes[0].toString()
    val iconEnumField = byType[iconType]?.methods?.singleOrNull { it.name == "<clinit>" }?.code()?.let { ic ->
        ic.indices.filter { (ic[it].ref() as? StringReference)?.string == MARK_READ_ICON }.flatMap { k ->
            (k + 1 until minOf(ic.size, k + 8)).mapNotNull { j ->
                (ic[j].ref() as? FieldReference)?.takeIf {
                    ic[j].opcode == Opcode.SPUT_OBJECT && it.type == iconType && it.definingClass == iconType
                }?.toString()
            }.take(1)
        }.distinct().singleOrNull()
    } ?: return false

    val listenerClass = byType[l] ?: return false
    val clickMethod = listenerClass.methods.singleOrNull {
        it.name == "onClick" && it.parameterTypes.map { p -> p.toString() } == listOf("Landroid/view/View;")
    } ?: return false
    val listenerTarget = listenerClass.methods.singleOrNull {
        it.name == "<init>" && it.parameterTypes.map { p -> p.toString() } == listOf("Ljava/lang/Object;", "I")
    }?.let { ctor ->
        val p1 = ctor.parameterRegister(1)
        ctor.code().filter { it.opcode == Opcode.IPUT_OBJECT && (it as TwoRegisterInstruction).registerA == p1 }
            .mapNotNull { (it.ref() as? FieldReference)?.takeIf { f -> f.definingClass == l && f.type == "Ljava/lang/Object;" }?.toString() }
            .singleOrNull()
    } ?: return false

    // Locate the details button builder and the newer top bar factory calling it.
    val detailsRef = barCode.mapNotNull { insn ->
        (insn.ref() as? MethodReference)?.takeIf {
            insn.opcode == Opcode.INVOKE_VIRTUAL && it.returnType == sp && it.parameterTypes.lastOrNull()?.toString() == MIG_SCHEME
        }
    }.map { it.toString() }.distinct().singleOrNull() ?: return false
    val detailsMethod = byType[detailsRef.substringBefore("->")]?.methods?.singleOrNull { it.hookId() == detailsRef } ?: return false
    if (MARK_READ_DETAILS_TAG !in detailsMethod.stringLiterals()) return false

    val factoryMethod = classes.asSequence()
        .flatMap { it.methods.asSequence() }
        .singleOrNull { m ->
            m.hookId() != olderBar.hookId()
                && m.returnType in FACTORY_RETURNS
                && m.code().any { it.ref()?.toString() == detailsRef }
        } ?: return false

    val fCode = factoryMethod.code()
    val returns = fCode.indices.filter { fCode[it].opcode == Opcode.RETURN_OBJECT }.sorted()
    val returnSites = returns.mapNotNull { r ->
        val reg = (fCode[r] as OneRegisterInstruction).registerA
        if (reg in 0..15) r to reg else null
    }
    if (returnSites.isEmpty()) return false

    val paramTypes = factoryMethod.parameterTypes.map { it.toString() }
    val self = if (AccessFlags.STATIC.isSet(factoryMethod.accessFlags)) 0 else 1
    fun paramReg(type: String): Int? = paramTypes.indices.singleOrNull { paramTypes[it] == type }?.let { idx ->
        factoryMethod.parameterRegister(self + idx)
    }
    val chatTypes = listOf(FB_USER_SESSION, THREAD_KEY_TYPE, MIG_SCHEME)
    val directParams = chatTypes.map { paramReg(it) }
    val heldChat = if (directParams.all { it == null } && chatTypes.none { it in paramTypes }) {
        factoryMethod.markHeldChat() ?: return false
    } else {
        emptyList()
    }
    val sessionReg: Int
    val threadReg: Int
    val migReg: Int
    if (heldChat.isEmpty()) {
        sessionReg = directParams[0] ?: return false
        threadReg = directParams[1] ?: return false
        migReg = directParams[2] ?: return false
    } else {
        val receiverReg = factoryMethod.parameterRegister(0)
        sessionReg = receiverReg
        threadReg = receiverReg
        migReg = receiverReg
    }
    val locals = factoryMethod.localRegisterCount()
    if (locals < 3) return false
    val outRegs = returnSites.map { it.second }.toSet()
    val scratch = (0 until minOf(16, locals)).filter { it !in outRegs }.take(3)
    if (scratch.size < 3 || scratch.any { it !in 0..15 }) return false

    // Rewrite MarkReadButton.button stub.
    val markReadCls = mutableClassDefByOrNull(MARK_READ_CLASS) ?: return false
    val stubMethod = markReadCls.methods.singleOrNull {
        it.name == "button"
            && AccessFlags.STATIC.isSet(it.accessFlags)
            && it.parameterTypes.map { p -> p.toString() } == listOf("Ljava/lang/Object;", "Ljava/lang/Object;", "Ljava/lang/Object;")
    } ?: return false

    val recipe = MarkReadRecipe(
        factory = factoryMethod,
        factoryReturns = returnSites,
        sessionReg = sessionReg,
        threadReg = threadReg,
        migReg = migReg,
        heldChat = heldChat,
        scratch = scratch,
        click = clickMethod,
        listenerTarget = listenerTarget,
        builder = b,
        builderScheme = bs,
        tagField = tf,
        listenerField = lf,
        iconSource = iconSource,
        iconProvider = ip,
        iconCast = iconCast,
        iconSetter = setterMethod.hookId(),
        icon = iconEnumField,
        listener = l,
        listenerCase = lc,
        spec = sp,
    )

    val built = MutableMethod(
        ImmutableMethod(
            stubMethod.definingClass,
            stubMethod.name,
            stubMethod.parameters,
            stubMethod.returnType,
            stubMethod.accessFlags,
            stubMethod.annotations,
            stubMethod.hiddenApiRestrictions,
            ImmutableMethodImplementation(7, emptyList(), emptyList(), emptyList()),
        ),
    )
    built.addInstructionsWithLabels(
        0,
        """
        invoke-static {p0, p1}, $MARK_READ_TAG
        move-result-object v1
        if-eqz v1, :none
        instance-of v0, p2, $MIG_SCHEME
        if-eqz v0, :none
        move-object v0, p2
        check-cast v0, $MIG_SCHEME
        invoke-static {}, $MARK_READ_LABEL
        move-result-object v2
        new-instance v3, ${recipe.builder}
        invoke-direct {v3, v2}, ${recipe.builder}-><init>($STRING)V
        iput-object v0, v3, ${recipe.builderScheme}
        invoke-static {}, ${recipe.iconSource}
        move-result-object v0
        invoke-static {v0}, ${recipe.iconProvider}
        move-result-object v0
        ${recipe.iconCast?.let { "check-cast v0, $it" }.orEmpty()}
        sget-object v2, ${recipe.icon}
        invoke-static {v2, v0, v3}, ${recipe.iconSetter}
        const-string v0, "$MARK_READ_VIEW_TAG"
        iput-object v0, v3, ${recipe.tagField}
        const/16 v0, ${recipe.listenerCase}
        new-instance v2, ${recipe.listener}
        invoke-direct {v2, v1, v0}, ${recipe.listener}-><init>(Ljava/lang/Object;I)V
        iput-object v2, v3, ${recipe.listenerField}
        new-instance v0, ${recipe.spec}
        invoke-direct {v0, v3}, ${recipe.spec}-><init>(${recipe.builder})V
        return-object v0
        :none
        const/4 v0, 0x0
        return-object v0
        """.trimIndent(),
    )
    markReadCls.methods.remove(stubMethod)
    markReadCls.methods.add(built)

    // Hook factory returns and entry.
    val mutableFactory = mutableClassDefBy(recipe.factory.definingClass).methods.first {
        it.name == recipe.factory.name && it.parameterTypes == recipe.factory.parameterTypes && it.returnType == recipe.factory.returnType
    }
    for ((site, listReg) in recipe.factoryReturns.sortedByDescending { it.first }) {
        mutableFactory.addInstructionsAtControlFlowLabel(
            site,
            """
            invoke-static {v$listReg}, $MARK_READ_ADD_TO
            move-result-object v$listReg
            invoke-static {v$listReg}, $LIST_COPY
            move-result-object v$listReg
            """.trimIndent(),
        )
    }
    val (a, bReg, c) = recipe.scratch
    mutableFactory.addInstructions(
        0,
        if (recipe.heldChat.isEmpty()) {
            """
            move-object/from16 v$a, v${recipe.sessionReg}
            move-object/from16 v$bReg, v${recipe.threadReg}
            move-object/from16 v$c, v${recipe.migReg}
            invoke-static {v$a, v$bReg, v$c}, $MARK_READ_ENTER
            """.trimIndent()
        } else {
            """
            move-object/from16 v$a, v${recipe.sessionReg}
            iget-object v$a, v$a, ${recipe.heldChat[0]}
            iget-object v$bReg, v$a, ${recipe.heldChat[2]}
            iget-object v$c, v$a, ${recipe.heldChat[3]}
            iget-object v$a, v$a, ${recipe.heldChat[1]}
            invoke-static {v$a, v$bReg, v$c}, $MARK_READ_ENTER
            """.trimIndent()
        },
    )

    // Hook shared top bar click listener.
    val mutableClick = mutableClassDefBy(recipe.click.definingClass).methods.first {
        it.name == recipe.click.name && it.parameterTypes == recipe.click.parameterTypes && it.returnType == recipe.click.returnType
    }
    if (mutableClick.parameterRegister(0) >= 2) {
        mutableClick.addInstructionsWithLabels(
            0,
            """
            move-object/from16 v0, p0
            iget-object v0, v0, ${recipe.listenerTarget}
            move-object/from16 v1, p1
            invoke-static {v0, v1}, $MARK_READ_CLICKED
            move-result v0
            if-eqz v0, :stock_click
            return-void
            """.trimIndent(),
            ExternalLabel("stock_click", mutableClick.getInstruction(0)),
        )
    }
    return true
}

/**
 * Callee markers for logging, debug and string helper calls that may receive the session/handler
 * register before the real outgoing broadcast call does and must never be mistaken for it.
 */
private val NOISE_CALLEE_HINTS = listOf(
    "StringBuilder",
    "BLog",
    "Log",
    "Systrace",
    "QuickPerformanceLogger",
    "Objects",
    "Preconditions",
)

/** Returns true when the invoke at this instruction targets a logging/debug/string helper. */
private fun isNoiseCall(insn: Instruction): Boolean {
    val ref = insn.ref() as? MethodReference ?: return true
    val callee = "${ref.definingClass}->${ref.name}"
    return NOISE_CALLEE_HINTS.any { callee.contains(it) }
}

/**
 * Resolves the register for a parameter slot of [method], or null when the method has no such
 * parameter or the resolved register is outside the method's register frame.
 */
private fun safeParameterRegister(method: MutableMethod, slot: Int): Int? {
    val registerCount = method.implementation?.registerCount ?: return null
    val register = runCatching { method.parameterRegister(slot) }.getOrNull() ?: return null
    return register.takeIf { it in 0 until registerCount }
}

/**
 * Skips only the outgoing "Seen" broadcast of the chat seen job. The rest of the method keeps
 * running, so Messenger still clears the local unread state when a chat is opened.
 */
private fun hookSeenBroadcast(mutable: MutableMethod): Boolean {
    val code = mutable.code()
    val trace = code.indexOfFirst { (it.ref() as? StringReference)?.string == CHAT_SEEN_TRACE }
    if (trace < 0) return false
    // The outgoing broadcast call does not always take the session register directly: on newer
    // builds it receives the handler (p1) or the message id (p2) instead, or is wrapped in a helper.
    val candidateRegisters = (0..2)
        .mapNotNull { slot -> safeParameterRegister(mutable, slot) }
        .toSet()
    val sendIndex = (trace + 1 until code.size).firstOrNull { index ->
        val insn = code[index]
        insn.opcode.name.startsWith("invoke") &&
            insn.args().any { it in candidateRegisters } &&
            !isNoiseCall(insn)
    }

    // Never abort the whole seen job here: when the outgoing call cannot be located the rest of
    // the method must keep running so Messenger still clears the local unread state.
    if (sendIndex == null) {
        messengerLog.warning(
            "Skipped chat seen broadcast hook on ${mutable.definingClass}->${mutable.name}: no outgoing broadcast call found",
        )
        return false
    }

    val locals = mutable.localRegisterCount()
    val used = code[sendIndex].args().toSet()
    val scratch = (0 until minOf(16, locals)).firstOrNull { it !in used } ?: return false

    // Skip the send itself, together with its move-result when the call returns a value.
    val after = when {
        sendIndex + 1 >= code.size -> -1
        code[sendIndex + 1].opcode in MOVE_RESULTS -> if (sendIndex + 2 < code.size) sendIndex + 2 else -1
        else -> sendIndex + 1
    }
    val labels = mutableListOf(ExternalLabel("stock_send", mutable.getInstruction(sendIndex)))
    if (after >= 0) labels.add(ExternalLabel("after_send", mutable.getInstruction(after)))
    mutable.addInstructionsWithLabels(
        sendIndex,
        """
        invoke-static {}, $HOOKS_CLASS->skipSeenBroadcast()Z
        move-result v$scratch
        if-eqz v$scratch, :stock_send
        ${if (after >= 0) "goto/16 :after_send" else "return-void"}
        """.trimIndent(),
        *labels.toTypedArray(),
    )
    return true
}

val hideReadReceiptsPatch = patch(
    name = "Hide read receipts",
    description = "Hides outgoing Seen status when opening a chat and adds a Mark as read button to the chat top bar.",
    default = true,
) {
    dependsOn(messengerExtensionPatch, messengerSettingsPatch)
    compatibleWith(*AppCompatibilities.messenger())

    executeBytecode {
        val classes = messengerClasses()
        val threadFields = resolveReadReceiptThreadFields(classes)
        var seenHooked = 0

        for (cls in classes) {
            for (method in cls.methods) {
                if (!method.isChatSeenBroadcast()) continue
                val threadField = threadFields[method.hookId()] ?: continue
                val mutable = mutableClassDefBy(cls.type).methods.first {
                    it.name == method.name && it.parameterTypes == method.parameterTypes && it.returnType == method.returnType
                }
                if (mutable.parameterRegister(0) < 1 || mutable.parameterRegister(2) > 15) {
                    messengerLog.warning("Skipped chat seen hook on ${cls.type}->${method.name}: unsafe register layout")
                    continue
                }
                // Only record the outgoing Seen here. The method keeps running so Messenger
                // still clears the local unread state, and the broadcast itself is skipped below.
                mutable.addInstructions(
                    0,
                    """
                    iget-object v0, p1, $threadField
                    invoke-static {p0, v0, p1, p2}, $HOOKS_CLASS->hideChatSeen(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;$STRING)Z
                    """.trimIndent(),
                )
                if (hookSeenBroadcast(mutable)) {
                    seenHooked++
                } else {
                    messengerLog.warning("Skipped chat seen broadcast hook on ${cls.type}->${method.name}: no outgoing broadcast call found")
                }
            }
        }

        if (seenHooked > 0) {
            enableMessengerStatus("hideReadReceipts")
        } else {
            messengerLog.warning("No Messenger chat seen broadcast hook matched this APK build.")
        }

        val buttonHooked = try {
            hookMarkReadButton(classes)
        } catch (e: Exception) {
            messengerLog.warning("Could not install Mark as read button: ${e.message}")
            false
        }
        if (buttonHooked) {
            enableMessengerStatus("markReadButton")
        }
    }
}
