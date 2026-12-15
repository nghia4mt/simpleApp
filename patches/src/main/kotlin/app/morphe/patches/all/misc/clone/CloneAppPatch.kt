package app.morphe.patches.all.misc.clone

import app.morphe.patcher.patch.patch

/**
 * Keeps the original package name without exposing a clone patch.
 */
internal val cloneAppPatch = patch {}

internal fun setOrGetFallbackPackageName(fallbackPackageName: String): String = fallbackPackageName
