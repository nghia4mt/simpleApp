package app.morphe.patches.all.misc.extension

import app.morphe.patches.shared.misc.extension.EXTENSION_CLASS_DESCRIPTOR
import app.morphe.patches.shared.misc.extension.ExtensionHook as SharedExtensionHook
import app.morphe.patches.shared.misc.extension.sharedExtensionPatch as extendShared

internal const val SHARED_UTILS_EXTENSION_CLASS = EXTENSION_CLASS_DESCRIPTOR

internal typealias ExtensionHook = SharedExtensionHook

internal fun sharedExtensionPatch(
    extensionName: String,
    vararg hooks: ExtensionHook,
) = extendShared(
    extensionName = extensionName,
    isYouTubeOrYouTubeMusic = extensionName == "youtube" || extensionName == "music",
    *hooks
)

internal fun sharedExtensionPatch(
    vararg hooks: ExtensionHook,
) = extendShared(
    isYouTubeOrYouTubeMusic = false,
    *hooks
)
