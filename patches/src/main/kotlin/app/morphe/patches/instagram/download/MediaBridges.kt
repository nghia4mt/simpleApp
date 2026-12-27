package app.morphe.patches.instagram.download

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.instagram.shared.EXTENSION_ROOT
import app.morphe.patches.instagram.shared.INSTAGRAM_EXTENSION_PACKAGE
import app.morphe.patches.instagram.shared.loadsLiteral
import app.morphe.patches.instagram.shared.loadsString
import app.morphe.patches.instagram.shared.methodRef
import app.morphe.patches.instagram.shared.readOnlyInstructions
import app.morphe.util.classDefForEachReferencing
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation

internal const val INSTAGRAM_MEDIA_CLASS = "$INSTAGRAM_EXTENSION_PACKAGE/download/InstagramMedia;"
internal const val VIDEO_VERSION_INTF = "Lcom/instagram/api/schemas/VideoVersionIntf;"
internal const val PANDO_VIDEO_VERSION = "Lcom/instagram/api/schemas/ImmutablePandoVideoVersion;"
internal const val IMAGE_INFO = "Lcom/instagram/model/mediasize/ImageInfo;"
internal const val PANDO_IMAGE_INFO = "Lcom/instagram/model/mediasize/ImmutablePandoImageInfo;"
internal const val IMAGE_URL = "Lcom/instagram/common/typedurl/ImageUrl;"

private data class BridgeSpec(
    val stubName: String,
    val receiverType: String,
    val invokeSmali: String,
    val primitiveReturn: Boolean = false,
)

private fun virtualCall(method: Method): String {
    val params = method.parameterTypes.joinToString("")
    return "invoke-virtual { p0 }, ${method.definingClass}->${method.name}($params)${method.returnType}"
}

private fun BytecodePatchContext.resolveInterfaceCall(
    patch: String,
    intfType: String,
    implType: String,
    field: String,
    returns: String,
): String {
    val intf = classDefByOrNull(intfType)
        ?: throw PatchException("$patch: missing interface $intfType")
    val impl = classDefByOrNull(implType)
        ?: throw PatchException("$patch: missing implementation $implType")
    val key = field.hashCode()
    val implGetters = impl.methods.filter { method ->
        method.parameterTypes.isEmpty() &&
            method.returnType == returns &&
            method.readOnlyInstructions().any { it.loadsLiteral(key) }
    }
    val implGetter = implGetters.singleOrNull() ?: throw PatchException(
        "$patch: expected one $implType getter for '$field', found ${implGetters.size}",
    )
    if (intf.methods.none {
            it.name == implGetter.name && it.parameterTypes.isEmpty() && it.returnType == returns
        }
    ) {
        throw PatchException("$patch: $intfType lacks ${implGetter.name}()$returns")
    }
    return "invoke-interface { p0 }, $intfType->${implGetter.name}()$returns"
}

private fun BytecodePatchContext.resolveKeptInterfaceCall(
    patch: String,
    intfType: String,
    name: String,
    returns: String,
): String {
    val intf = classDefByOrNull(intfType)
        ?: throw PatchException("$patch: missing interface $intfType")
    if (intf.methods.none { it.name == name && it.parameterTypes.isEmpty() && it.returnType == returns }) {
        throw PatchException("$patch: $intfType lacks $name()$returns")
    }
    return "invoke-interface { p0 }, $intfType->$name()$returns"
}

private fun BytecodePatchContext.applyBridgeSpecs(patch: String, specs: List<BridgeSpec>) {
    val owner = mutableClassDefBy(INSTAGRAM_MEDIA_CLASS)
    for (spec in specs) {
        val stub = owner.methods.singleOrNull {
            it.name == spec.stubName &&
                AccessFlags.STATIC.isSet(it.accessFlags) &&
                it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;")
        } ?: throw PatchException("$patch: $INSTAGRAM_MEDIA_CLASS lacks static ${spec.stubName}(Object)")

        // Skip if another download patch already populated this bridge.
        val instructions = stub.implementation?.instructions?.toList().orEmpty()
        if (instructions.size > 2) continue

        val returnInsn = if (spec.primitiveReturn) {
            "move-result p0\nreturn p0"
        } else {
            "move-result-object p0\nreturn-object p0"
        }
        val nilInsn = if (spec.primitiveReturn) "const/4 p0, 0x0\nreturn p0" else "const/4 p0, 0x0\nreturn-object p0"
        stub.addInstructions(
            0,
            """
                if-nez p0, :non_null
                $nilInsn
                :non_null
                check-cast p0, ${spec.receiverType}
                ${spec.invokeSmali}
                $returnInsn
            """.trimIndent(),
        )
    }
}

internal fun replaceMediaStub(
    patch: String,
    name: String,
    params: List<String>,
    returnType: String,
    registers: Int,
    smaliBody: String,
    context: BytecodePatchContext,
) {
    val owner = context.mutableClassDefBy(INSTAGRAM_MEDIA_CLASS)
    val stub = owner.methods.singleOrNull {
        it.name == name &&
            AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.returnType == returnType &&
            it.parameterTypes.map(CharSequence::toString) == params
    } ?: throw PatchException(
        "$patch: $INSTAGRAM_MEDIA_CLASS lacks static $name(${params.joinToString("")})$returnType",
    )
    val replacement: MutableMethod = ImmutableMethod(
        stub.definingClass,
        stub.name,
        stub.parameters,
        stub.returnType,
        stub.accessFlags,
        stub.annotations,
        stub.hiddenApiRestrictions,
        ImmutableMethodImplementation(registers, emptyList(), null, null),
    ).toMutable().apply {
        addInstructions(0, smaliBody.trimIndent())
    }
    owner.methods.remove(stub)
    owner.methods.add(replacement)
}

internal fun BytecodePatchContext.wireCoreMediaBridges(patch: String) {
    val models = resolvedModels()
    val videoVersions = resolvePandoGetter(patch, models.media, "video_versions", "Ljava/util/List;")
    val dashManifest = resolvePandoGetter(patch, models.media, "video_dash_manifest", "Ljava/lang/String;")
    val owner = resolvePandoGetter(patch, models.media, "user", models.user)
    val takenAt = resolvePandoGetter(patch, models.media, "taken_at", "Ljava/lang/Long;")
    val username = resolvePandoGetter(patch, models.user, "username", "Ljava/lang/String;")
    val mediaId = resolveMediaIdGetter(patch, models.media)

    applyBridgeSpecs(
        patch,
        listOf(
            BridgeSpec("videoVersions", models.media, virtualCall(videoVersions)),
            BridgeSpec("dashManifest", models.media, virtualCall(dashManifest)),
            BridgeSpec("mediaId", models.media, virtualCall(mediaId)),
            BridgeSpec("owner", models.media, virtualCall(owner)),
            BridgeSpec("takenAt", models.media, virtualCall(takenAt)),
            BridgeSpec("username", models.user, virtualCall(username)),
            BridgeSpec(
                "versionUrl",
                VIDEO_VERSION_INTF,
                resolveInterfaceCall(patch, VIDEO_VERSION_INTF, PANDO_VIDEO_VERSION, "url", "Ljava/lang/String;"),
            ),
            BridgeSpec(
                "versionWidth",
                VIDEO_VERSION_INTF,
                resolveInterfaceCall(patch, VIDEO_VERSION_INTF, PANDO_VIDEO_VERSION, "width", "Ljava/lang/Integer;"),
            ),
            BridgeSpec(
                "versionHeight",
                VIDEO_VERSION_INTF,
                resolveInterfaceCall(patch, VIDEO_VERSION_INTF, PANDO_VIDEO_VERSION, "height", "Ljava/lang/Integer;"),
            ),
        ),
    )
}

internal fun BytecodePatchContext.wireImageBridges(patch: String) {
    val models = resolvedModels()
    val imageInfo = resolvePandoGetter(patch, models.media, "image_versions2", IMAGE_INFO)
    applyBridgeSpecs(
        patch,
        listOf(
            BridgeSpec("imageVersions", models.media, virtualCall(imageInfo)),
            BridgeSpec(
                "imageCandidates",
                IMAGE_INFO,
                resolveInterfaceCall(patch, IMAGE_INFO, PANDO_IMAGE_INFO, "candidates", "Ljava/util/List;"),
            ),
            BridgeSpec(
                "candidateUrl",
                IMAGE_URL,
                resolveKeptInterfaceCall(patch, IMAGE_URL, "getUrl", "Ljava/lang/String;"),
            ),
            BridgeSpec(
                "candidateWidth",
                IMAGE_URL,
                resolveKeptInterfaceCall(patch, IMAGE_URL, "getWidth", "I"),
                primitiveReturn = true,
            ).let { spec ->
                // candidateWidth returns boxed Integer in InstagramMedia
                BridgeSpec(
                    spec.stubName,
                    spec.receiverType,
                    "${spec.invokeSmali}\nmove-result p0\ninvoke-static { p0 }, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;",
                )
            },
            BridgeSpec(
                "candidateHeight",
                IMAGE_URL,
                "${resolveKeptInterfaceCall(patch, IMAGE_URL, "getHeight", "I")}\nmove-result p0\ninvoke-static { p0 }, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;",
            ),
        ),
    )
}

internal fun BytecodePatchContext.wireCarouselBridge(patch: String): Method {
    val models = resolvedModels()
    val carousel = resolvePandoGetter(patch, models.media, "carousel_media", "Ljava/util/List;")
    applyBridgeSpecs(patch, listOf(BridgeSpec("carouselMedia", models.media, virtualCall(carousel))))
    return carousel
}

internal const val OPTION_TYPE = "Lcom/instagram/feed/media/mediaoption/MediaOption\$Option;"
internal const val DOWNLOAD_OPTION = "$OPTION_TYPE->DOWNLOAD:$OPTION_TYPE"
internal const val USER_SESSION_TYPE = "Lcom/instagram/common/session/UserSession;"
private const val ELIGIBILITY_PATH = "clips/item/check_third_party_downloads_eligibility/"

internal fun BytecodePatchContext.resolveDownloadEligibilityCheck(patch: String): Method {
    val flows = mutableListOf<Method>()
    classDefForEachReferencing(strings = listOf(ELIGIBILITY_PATH)) { cls ->
        if (cls.type.startsWith(EXTENSION_ROOT)) return@classDefForEachReferencing
        cls.methods.filterTo(flows) { method ->
            !(method.parameterTypes.map(CharSequence::toString) == listOf("I") &&
                method.returnType == "Ljava/lang/String;") &&
                method.loadsString(ELIGIBILITY_PATH)
        }
    }
    val flow = flows.singleOrNull() ?: throw PatchException(
        "$patch: expected one download eligibility flow loading '$ELIGIBILITY_PATH', found ${flows.size}",
    )
    val calls = flow.readOnlyInstructions().mapNotNull { it.methodRef() }
        .filter { it.definingClass == flow.definingClass }
    val owner = classDefByOrNull(flow.definingClass)
        ?: throw PatchException("$patch: missing class ${flow.definingClass}")
    val checks = owner.methods.filter { method ->
        val params = method.parameterTypes.map(CharSequence::toString)
        !AccessFlags.STATIC.isSet(method.accessFlags) &&
            method.returnType == "Z" &&
            params.size == 2 &&
            USER_SESSION_TYPE in params &&
            params.all { it.startsWith("L") } &&
            calls.any {
                it.name == method.name &&
                    it.returnType == method.returnType &&
                    it.parameterTypes.map(CharSequence::toString) == params
            }
    }
    return checks.singleOrNull() ?: throw PatchException(
        "$patch: expected one download check on ${owner.type}, found ${checks.size}",
    )
}

internal fun BytecodePatchContext.wireStoryMusicBridges(patch: String) {
    val models = resolvedModels()
    val photoWithMusic = resolvePandoGetter(
        patch,
        models.media,
        "is_story_image_with_music",
        "Ljava/lang/Boolean;",
    )
    val originalType = resolvePandoGetter(
        patch,
        models.media,
        "original_media_type",
        "Ljava/lang/Integer;",
    )
    applyBridgeSpecs(
        patch,
        listOf(
            BridgeSpec("storyImageWithMusic", models.media, virtualCall(photoWithMusic)),
            BridgeSpec("originalMediaType", models.media, virtualCall(originalType)),
        ),
    )
}
