/*
 * Forked from:
 * https://github.com/RookieEnough/De-Vanced/blob/9ac979883a6b6eeab5cefb4fc5d955073f2f2bc2/patches/src/main/kotlin/app/morphe/patches/shared/compat/AppCompatibilities.kt
 * (GPL-3.0), by way of
 * https://github.com/icysymmetra/tiktok-patches-for-morphe/blob/ebf6296845cb889608cdc6681348ccb2e550f2bc/patches/src/main/kotlin/app/morphe/patches/shared/compat/AppCompatibilities.kt
 * That copy cites a ReVanced path that never held this file; `AppTarget` is Morphe's own API.
 *
 * Central Morphe `Compatibility` metadata so Morphe Manager shows human-readable app names.
 */
package app.morphe.patches.shared.compat

import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

internal object AppCompatibilities {
    private const val TIKTOK_COLOR = 0xFE2C55

    /**
     * SHA-256 of TikTok's signing certificate (CN=musical.ly): the "certificate SHA-256 digest"
     * that `apksigner verify --print-certs` prints for every retained vendor build. Morphe Manager
     * holds an APK picked from storage to it and warns before patching one another key signed,
     * which is the only check a user gets against a repackaged "TikTok mod".
     */
    const val TIKTOK_SIGNER_SHA256 = "9041803e91bcb814b4b4399fb5c85a91640b755e5e8ba76813814bf4cf2ab5ba"

    /** TikTok 48.2.1's version code. APKMirror carries its universal APK and a split bundle. */
    const val TIKTOK_4821_VERSION_CODE = 2024802010

    /** The version codes of every declared TikTok build. */
    val TIKTOK_VERSION_CODES = setOf(TIKTOK_4821_VERSION_CODE)

    /** TikTok's package name. */
    const val TIKTOK_PACKAGE = "com.zhiliaoapp.musically"

    /**
     * Targets: the TikTok global package, 48.2.1 only. Only the newest stable build is declared:
     * when a newer one is supported, the one before it is dropped in the same release, so every
     * patch is read against one fixture.
     */
    fun tiktok(): Array<Compatibility> = arrayOf(
        Compatibility(
            name = "TikTok",
            packageName = TIKTOK_PACKAGE,
            appIconColor = TIKTOK_COLOR,
            signatures = setOf(TIKTOK_SIGNER_SHA256),
            targets = listOf(
                AppTarget(version = "48.2.1", versionCode = TIKTOK_4821_VERSION_CODE),
            ),
        ),
    )

    private const val GBOARD_COLOR = 0x1A73E8

    /** Gboard's package name. */
    const val GBOARD_PACKAGE = "com.google.android.inputmethod.latin"

    fun gboard(): Array<Compatibility> = arrayOf(
        Compatibility(
            name = "Gboard",
            packageName = GBOARD_PACKAGE,
            appIconColor = GBOARD_COLOR,
        ),
    )

    /** Every app the bundle declares, for the checks that cover all of them. */
    fun declared(): List<Compatibility> = tiktok().toList() + gboard().toList()
}
