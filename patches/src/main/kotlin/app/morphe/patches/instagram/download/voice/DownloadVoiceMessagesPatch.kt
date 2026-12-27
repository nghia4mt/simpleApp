package app.morphe.patches.instagram.download.voice

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.download.direct.applyDirectSaver
import app.morphe.patches.instagram.download.direct.findDirectMessageSaveFlag
import app.morphe.patches.instagram.download.direct.findDirectSaver
import app.morphe.patches.instagram.download.direct.hookDirectSaveMenuOnce
import app.morphe.patches.instagram.download.resolvedModels
import app.morphe.patches.instagram.misc.extension.instagramExtensionPatch
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_EXTENSION_PACKAGE
import app.morphe.patches.instagram.shared.enableInstagramStatus
import app.morphe.patches.instagram.shared.fieldRef
import app.morphe.patches.instagram.shared.invokeRegisters
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.methodRef
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.patches.instagram.shared.ref
import app.morphe.patches.instagram.shared.requireInstagramStatus
import app.morphe.patches.instagram.shared.writesRegister
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.classDefForEachReferencing
import app.morphe.util.executeBytecode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

private const val PATCH_NAME = "Download voice messages"
private const val VOICE_MESSAGE_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/download/VoiceMessage;"
private const val AUDIO_SOURCE_TRACE = "prepare audio source link"
private const val VIEW_MODE_KEY = "view_mode"
private const val WAVEFORM_KEY = "waveform_data"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val PLAYER_REACH = 40
private val SCHEMA_NAME = Regex("[A-Za-z0-9_.-]+")

private data class TreeReadSpec(
    val schema: String,
    val typeId: Int,
    val call: MethodReference,
    val typeFirst: Boolean,
)

private data class VoiceReadsSpec(
    val messageType: String,
    val voiceField: FieldReference,
    val mediaField: FieldReference,
    val steps: List<MethodReference>,
    val sourceField: FieldReference,
    val addressInsn: Instruction,
    val viewModeField: FieldReference,
    val treeRead: TreeReadSpec?,
    val wrapCtor: MethodReference?,
)

private fun refuseVoice(why: String): Nothing = throw PatchException("$PATCH_NAME: $why")

private fun Instruction.isGetterOn(type: String): Boolean {
    val call = methodRef() ?: return false
    return (opcode == Opcode.INVOKE_VIRTUAL || opcode == Opcode.INVOKE_INTERFACE) &&
        call.definingClass == type &&
        call.parameterTypes.isEmpty()
}

private fun Instruction.readsTreeOn(from: Int, media: String): Boolean {
    val call = methodRef() ?: return false
    val params = call.parameterTypes.map(CharSequence::toString)
    return opcode == Opcode.INVOKE_VIRTUAL &&
        call.definingClass == media &&
        (params == listOf(STRING, "I") || params == listOf("I", STRING)) &&
        call.returnType.startsWith("L") &&
        invokeRegisters().firstOrNull() == from
}

private fun Instruction.readsTreeHelperOn(from: Int, media: String): Boolean {
    val call = methodRef() ?: return false
    return opcode == Opcode.INVOKE_STATIC &&
        call.parameterTypes.map(CharSequence::toString) == listOf(media, "I", "I") &&
        call.returnType.startsWith("L") &&
        invokeRegisters().firstOrNull() == from
}

private fun extractTreeRead(code: List<Instruction>, after: Int, at: Int): TreeReadSpec {
    val call = code[at].methodRef()!!
    val regs = code[at].invokeRegisters()
    val typeFirst = call.parameterTypes.map(CharSequence::toString) == listOf("I", STRING)
    val schemaReg = if (typeFirst) regs[2] else regs[1]
    val typeReg = if (typeFirst) regs[1] else regs[2]
    val schema = (after..at).reversed()
        .firstOrNull { code[it].writesRegister(schemaReg) }
        ?.let { (code[it].ref() as? StringReference)?.string }
        ?.takeIf { it.matches(SCHEMA_NAME) }
        ?: refuseVoice("cannot resolve audio tree schema name")
    val typeId = (after..at).reversed()
        .firstOrNull { code[it].writesRegister(typeReg) }
        ?.let { code[it] as? NarrowLiteralInstruction }
        ?.narrowLiteral
        ?: refuseVoice("cannot resolve audio tree type id")
    return TreeReadSpec(schema, typeId, call, typeFirst)
}

private fun BytecodePatchContext.extractHelperTreeRead(code: List<Instruction>, after: Int, at: Int): TreeReadSpec {
    val called = code[at].methodRef()!!
    val typeReg = code[at].invokeRegisters()[1]
    val typeId = (after..at).reversed()
        .firstOrNull { code[it].writesRegister(typeReg) }
        ?.let { code[it] as? NarrowLiteralInstruction }
        ?.narrowLiteral
        ?: refuseVoice("cannot resolve helper tree type id")
    val helper = classDefByOrNull(called.definingClass)?.methods?.singleOrNull {
        it.name == called.name &&
            it.parameterTypes.map(CharSequence::toString) == called.parameterTypes.map(CharSequence::toString)
    } ?: refuseVoice("missing player model helper ${called.definingClass}->${called.name}")
    val hCode = helper.readOnlyInstructions()
    val readIdx = hCode.indexOfFirst { it.methodRef()?.definingClass == called.parameterTypes[0].toString() }
    val schema = hCode.take(readIdx + 1)
        .mapNotNull { (it.ref() as? StringReference)?.string }
        .lastOrNull { it.matches(SCHEMA_NAME) }
        ?: refuseVoice("cannot resolve schema from helper ${called.name}")
    val readCall = hCode[readIdx].methodRef()!!
    return TreeReadSpec(schema, typeId, readCall, readCall.parameterTypes.firstOrNull()?.toString() == "I")
}

private fun BytecodePatchContext.findVoiceReads(messageType: String): VoiceReadsSpec {
    val mediaType = resolvedModels().media
    val players = mutableListOf<Method>()
    classDefForEachReferencing(strings = listOf(AUDIO_SOURCE_TRACE)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        cls.methods.filterTo(players) { it.loadsString(AUDIO_SOURCE_TRACE) }
    }
    val player = players.singleOrNull()
        ?: refuseVoice("expected one method loading '$AUDIO_SOURCE_TRACE', found ${players.size}")
    val code = player.readOnlyInstructions()
    val from = code.indexOfFirst { (it.ref() as? StringReference)?.string == AUDIO_SOURCE_TRACE }

    fun nextInsn(after: Int, what: String, pred: (Instruction) -> Boolean): Int =
        (after + 1..minOf(after + 6, code.lastIndex)).firstOrNull { pred(code[it]) }
            ?: refuseVoice("player does not read $what")

    val voiceAt = nextInsn(from, "voice media") {
        it.opcode == Opcode.IGET_OBJECT &&
            it.fieldRef()?.let { f -> f.definingClass == messageType && f.type.startsWith("L") } == true
    }
    val voiceField = code[voiceAt].fieldRef()!!
    val voiceReg = (code[voiceAt] as TwoRegisterInstruction).registerA

    val mediaAt = (voiceAt + 1..minOf(voiceAt + PLAYER_REACH, code.lastIndex)).singleOrNull {
        code[it].opcode == Opcode.IGET_OBJECT &&
            (code[it] as TwoRegisterInstruction).registerB == voiceReg &&
            code[it].fieldRef()?.let { f -> f.definingClass == voiceField.type && f.type == mediaType } == true
    } ?: refuseVoice("player does not read voice media's $mediaType")
    val mediaField = code[mediaAt].fieldRef()!!
    val mediaReg = (code[mediaAt] as TwoRegisterInstruction).registerA

    val treeAt = nextInsn(mediaAt, "audio tree") {
        it.readsTreeOn(mediaReg, mediaType) ||
            it.readsTreeHelperOn(mediaReg, mediaType) ||
            (it.opcode == Opcode.INVOKE_STATIC && it.invokeRegisters() == listOf(mediaReg) &&
                it.methodRef()?.returnType?.startsWith("L") == true)
    }
    if (code.getOrNull(treeAt + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT) {
        refuseVoice("player discards audio tree")
    }
    val treeSpec = when {
        code[treeAt].readsTreeOn(mediaReg, mediaType) -> extractTreeRead(code, mediaAt, treeAt)
        code[treeAt].readsTreeHelperOn(mediaReg, mediaType) -> extractHelperTreeRead(code, mediaAt, treeAt)
        else -> null
    }
    val modelReg = (code[treeAt + 1] as OneRegisterInstruction).registerA

    val wrapAt = (treeAt + 2..minOf(treeAt + 7, code.lastIndex)).firstOrNull { idx ->
        code[idx].opcode == Opcode.INVOKE_DIRECT &&
            code[idx].methodRef()?.let { it.name == "<init>" && it.parameterTypes.size == 1 } == true &&
            code[idx].invokeRegisters().getOrNull(1) == modelReg
    }
    val audioInputReg = wrapAt?.let { code[it].invokeRegisters().first() } ?: modelReg
    val audioAt = nextInsn(wrapAt ?: (treeAt + 1), "media audio") {
        it.opcode == Opcode.INVOKE_STATIC &&
            it.invokeRegisters() == listOf(audioInputReg) &&
            it.methodRef()?.returnType?.startsWith("L") == true
    }
    if (code.getOrNull(audioAt + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT) {
        refuseVoice("player discards audio object")
    }
    val audioType = code[audioAt].methodRef()!!.returnType
    val audioReg = (code[audioAt + 1] as OneRegisterInstruction).registerA

    val sourceAt = (voiceAt + 1..audioAt).singleOrNull {
        code[it].opcode == Opcode.IGET_OBJECT &&
            code[it].fieldRef()?.definingClass == audioType &&
            (code[it] as TwoRegisterInstruction).registerB == audioReg
    } ?: refuseVoice("player does not read audio source")
    val sourceField = code[sourceAt].fieldRef()!!
    val sourceReg = (code[sourceAt] as TwoRegisterInstruction).registerA

    val addressAt = nextInsn(sourceAt, "audio URL") {
        it.isGetterOn(sourceField.type) &&
            it.methodRef()?.returnType == STRING &&
            it.invokeRegisters() == listOf(sourceReg)
    }

    // Find view_mode field from voice media JSON parser
    val parsers = mutableListOf<Method>()
    classDefForEachReferencing(strings = listOf(VIEW_MODE_KEY, WAVEFORM_KEY)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        cls.methods.filterTo(parsers) { m ->
            m.loadsString(VIEW_MODE_KEY) &&
                m.loadsString(WAVEFORM_KEY) &&
                m.readOnlyInstructions().any {
                    it.opcode == Opcode.NEW_INSTANCE && (it.ref() as? TypeReference)?.type == voiceField.type
                }
        }
    }
    val parser = parsers.singleOrNull()
        ?: refuseVoice("expected one voice media parser for ${voiceField.type}, found ${parsers.size}")
    val pCode = parser.readOnlyInstructions()
    val vmLoad = pCode.indexOfFirst { (it.ref() as? StringReference)?.string == VIEW_MODE_KEY }
    val vmReadAt = (vmLoad + 1..minOf(vmLoad + 6, pCode.lastIndex))
        .firstOrNull { pCode[it].opcode == Opcode.MOVE_RESULT_OBJECT }
        ?: refuseVoice("parser does not read value for '$VIEW_MODE_KEY'")
    val vmReg = (pCode[vmReadAt] as OneRegisterInstruction).registerA
    val viewModeField = pCode
        .filter {
            it.opcode == Opcode.IPUT_OBJECT &&
                (it as TwoRegisterInstruction).registerA == vmReg &&
                it.fieldRef()?.let { f -> f.definingClass == voiceField.type && f.type == STRING } == true
        }
        .mapNotNull { it.fieldRef() }
        .singleOrNull()
        ?: refuseVoice("expected one view_mode field on ${voiceField.type}")

    return VoiceReadsSpec(
        messageType = messageType,
        voiceField = voiceField,
        mediaField = mediaField,
        steps = listOf(treeSpec?.call ?: code[treeAt].methodRef()!!, code[audioAt].methodRef()!!),
        sourceField = sourceField,
        addressInsn = code[addressAt],
        viewModeField = viewModeField,
        treeRead = treeSpec,
        wrapCtor = wrapAt?.let { code[it].methodRef() },
    )
}

private fun BytecodePatchContext.replaceVoiceStub(name: String, registers: Int, body: String) {
    val owner = mutableClassDefBy(VOICE_MESSAGE_CLASS)
    val stub = owner.methods.singleOrNull {
        it.name == name &&
            AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.parameterTypes.map(CharSequence::toString) == listOf(OBJECT) &&
            it.returnType == STRING
    } ?: refuseVoice("$VOICE_MESSAGE_CLASS lacks static String $name(Object)")
    val replacement = ImmutableMethod(
        stub.definingClass,
        stub.name,
        stub.parameters,
        stub.returnType,
        stub.accessFlags,
        stub.annotations,
        stub.hiddenApiRestrictions,
        ImmutableMethodImplementation(registers + 1, emptyList(), null, null),
    ).toMutable().apply {
        addInstructions(0, body.trimIndent())
    }
    owner.methods.remove(stub)
    owner.methods.add(replacement)
}

private fun BytecodePatchContext.applyVoiceMessageHooks() {
    val (messageType, _) = findDirectMessageSaveFlag()
    val reads = findVoiceReads(messageType)
    val directSaver = findDirectSaver(messageType)
    hookDirectSaveMenuOnce()
    applyDirectSaver(directSaver)

    val treeSmali = reads.treeRead?.let { tree ->
        val args = if (tree.typeFirst) "v1, v3, v2" else "v1, v2, v3"
        """
            const-string v2, "${tree.schema}"
            const v3, ${tree.typeId}
            invoke-virtual { $args }, ${reads.steps[0]}
        """.trimIndent()
    } ?: "invoke-static { v1 }, ${reads.steps[0]}"

    val wrapSmali = reads.wrapCtor?.let { ctor ->
        """
            new-instance v2, ${ctor.definingClass}
            invoke-direct { v2, v1 }, $ctor
            invoke-static { v2 }, ${reads.steps[1]}
        """.trimIndent()
    } ?: "invoke-static { v1 }, ${reads.steps[1]}"

    val addrInvoke = if (reads.addressInsn.opcode == Opcode.INVOKE_INTERFACE) "invoke-interface" else "invoke-virtual"
    val addrCall = reads.addressInsn.methodRef()!!
    val audioRegs = if (reads.treeRead != null) 4 else if (reads.wrapCtor != null) 3 else 2

    replaceVoiceStub(
        "audio",
        audioRegs,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${reads.messageType}
            if-eqz v1, :none
            check-cast p0, ${reads.messageType}
            iget-object v1, p0, ${reads.voiceField}
            if-eqz v1, :none
            iget-object v1, v1, ${reads.mediaField}
            if-eqz v1, :none
            $treeSmali
            move-result-object v1
            if-eqz v1, :none
            $wrapSmali
            move-result-object v1
            if-eqz v1, :none
            iget-object v1, v1, ${reads.sourceField}
            if-eqz v1, :none
            $addrInvoke { v1 }, $addrCall
            move-result-object v0
            :none
            return-object v0
        """,
    )

    replaceVoiceStub(
        "viewMode",
        2,
        """
            const/4 v0, 0x0
            if-eqz p0, :none
            instance-of v1, p0, ${reads.messageType}
            if-eqz v1, :none
            check-cast p0, ${reads.messageType}
            iget-object v1, p0, ${reads.voiceField}
            if-eqz v1, :none
            iget-object v0, v1, ${reads.viewModeField}
            :none
            return-object v0
        """,
    )
}

@Suppress("unused")
val downloadVoiceMessagesPatch = patch(
    name = PATCH_NAME,
    description = "Adds Save to the long-press menu of DM voice messages to download the audio clip.",
    default = true,
) {
    dependsOn(instagramExtensionPatch)
    compatibleWith(*AppCompatibilities.instagram())

    executeBytecode {
        requireInstagramStatus("downloadVoiceMessages")
        applyVoiceMessageHooks()
        enableInstagramStatus("downloadVoiceMessages")
    }
}
