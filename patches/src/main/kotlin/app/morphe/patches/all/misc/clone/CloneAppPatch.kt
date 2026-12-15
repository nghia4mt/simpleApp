package app.morphe.patches.all.misc.clone

/**
 * Keeps the original package name without exposing a clone patch.
 */
internal fun setOrGetFallbackPackageName(fallbackPackageName: String): String = fallbackPackageName
