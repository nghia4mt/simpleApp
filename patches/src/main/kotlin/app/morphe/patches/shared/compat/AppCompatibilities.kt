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

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.SupportedAbi

internal object AppCompatibilities {
    private const val TIKTOK_COLOR = 0xFE2C55

    /**
     * SHA-256 of TikTok's signing certificate (CN=musical.ly): the "certificate SHA-256 digest"
     * that `apksigner verify --print-certs` prints for every retained vendor build. Morphe Manager
     * holds an APK picked from storage to it and warns before patching one another key signed,
     * which is the only check a user gets against a repackaged "TikTok mod".
     */
    const val TIKTOK_SIGNER_SHA256 = "9041803e91bcb814b4b4399fb5c85a91640b755e5e8ba76813814bf4cf2ab5ba"

    const val TIKTOK_4833_VERSION_CODE = 2024803030
    const val TIKTOK_4821_VERSION_CODE = 2024802010

    /** The version codes of every declared TikTok build. */
    val TIKTOK_VERSION_CODES = setOf(TIKTOK_4833_VERSION_CODE, TIKTOK_4821_VERSION_CODE)

    /** TikTok's package name. */
    const val TIKTOK_PACKAGE = "com.zhiliaoapp.musically"

    /**
     * Targets: the TikTok global package.
     */
    fun tiktok(): Array<Compatibility> = arrayOf(
        Compatibility(
            name = "TikTok",
            packageName = TIKTOK_PACKAGE,
            appIconColor = TIKTOK_COLOR,
            signatures = setOf(TIKTOK_SIGNER_SHA256),
            targets = listOf(
                AppTarget(version = "48.3.3", versionCode = TIKTOK_4833_VERSION_CODE),
                AppTarget(version = "48.2.1", versionCode = TIKTOK_4821_VERSION_CODE),
            ),
        ),
    )

    private const val GBOARD_COLOR = 0x1A73E8

    /** Gboard's package name. */
    const val GBOARD_PACKAGE = "com.google.android.inputmethod.latin"

    /** Official Gboard 18.8.4.1022711984-release-arm64-v8a version code. */
    const val GBOARD_1884_VERSION_CODE = 176125094

    /** Official Gboard 18.8.4.1022711984-release-arm64-v8a version name. */
    const val GBOARD_1884_VERSION_NAME = "18.8.4.1022711984-release-arm64-v8a"

    /** Official Gboard 18.8.3.1022711984-release-arm64-v8a version code. */
    const val GBOARD_1883_VERSION_CODE = 176125038

    /** Official Gboard 18.8.3.1022711984-release-arm64-v8a version name. */
    const val GBOARD_1883_VERSION_NAME = "18.8.3.1022711984-release-arm64-v8a"

    /** Official Google LLC signing certificate SHA-256 digests for Gboard (Android 13+ and earlier). */
    val GBOARD_SIGNERS_SHA256 = setOf(
        "7ce83c1b71f3d572fed04c8d40c5cb10ff75e6d87d9df6fbd53f0468c2905053",
        "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83",
    )

    fun gboard(): Array<Compatibility> = arrayOf(
        Compatibility(
            name = "Gboard",
            packageName = GBOARD_PACKAGE,
            appIconColor = GBOARD_COLOR,
            signatures = GBOARD_SIGNERS_SHA256,
            targets = listOf(
                AppTarget(
                    version = GBOARD_1884_VERSION_NAME,
                    versionCode = GBOARD_1884_VERSION_CODE,
                    isExperimental = true,
                ),
                AppTarget(version = GBOARD_1883_VERSION_NAME, versionCode = GBOARD_1883_VERSION_CODE),
            ),
        ),
    )

    private const val FACEBOOK_COLOR = 0x0866FF

    const val FACEBOOK_PACKAGE = "com.facebook.katana"

    const val FACEBOOK_SIGNER_SHA256 = "e3f9e1e0cf99d0e56a055ba65e241b3399f7cea524326b0cdd6ec1327ed0fdc1"
    const val META_ROTATED_SIGNER_SHA256 = "911d604446084ca7f4760b775bfc160fa8702441240a7258645d7a72c4312d27"

    const val FACEBOOK_TARGET_VERSION = "591.1.0.61.56"
    const val FACEBOOK_TARGET_VERSION_CODE = 708120120

    const val FACEBOOK_PREVIOUS_VERSION = "590.1.0.55.111"
    const val FACEBOOK_PREVIOUS_VERSION_CODE = 708024990
    const val FACEBOOK_V7A_PREVIOUS_VERSION_CODE = 708024989

    const val FACEBOOK_TARGET_MIN_SDK = 30

    fun facebook(): Array<Compatibility> = arrayOf(
        Compatibility(
            name = "Facebook",
            packageName = FACEBOOK_PACKAGE,
            apkFileType = ApkFileType.APKM,
            appIconColor = FACEBOOK_COLOR,
            signatures = setOf(FACEBOOK_SIGNER_SHA256, META_ROTATED_SIGNER_SHA256),
            targets = listOf(
                AppTarget(
                    version = FACEBOOK_TARGET_VERSION,
                    versionCodes = mapOf(
                        SupportedAbi.ARM64_V8A to FACEBOOK_TARGET_VERSION_CODE,
                    ),
                    minSdk = FACEBOOK_TARGET_MIN_SDK,
                ),
                AppTarget(
                    version = FACEBOOK_PREVIOUS_VERSION,
                    versionCodes = mapOf(
                        SupportedAbi.ARM64_V8A to FACEBOOK_PREVIOUS_VERSION_CODE,
                        SupportedAbi.ARMEABI_V7A to FACEBOOK_V7A_PREVIOUS_VERSION_CODE,
                    ),
                    minSdk = FACEBOOK_TARGET_MIN_SDK,
                ),
            ),
        ),
    )

    private const val MESSENGER_COLOR = 0x0084FF

    const val MESSENGER_PACKAGE = "com.facebook.orca"
    const val MESSENGER_TARGET_VERSION = "591.1.0.72.94"
    const val MESSENGER_TARGET_MIN_SDK = 28

    /** Stock arm64-v8a build version codes for Messenger 591.1.0.72.94. */
    val MESSENGER_TARGET_VERSION_CODES = listOf(348119572)

    fun messenger(): Array<Compatibility> = arrayOf(
        Compatibility(
            name = "Messenger",
            packageName = MESSENGER_PACKAGE,
            apkFileType = ApkFileType.APK,
            appIconColor = MESSENGER_COLOR,
            signatures = setOf(FACEBOOK_SIGNER_SHA256, META_ROTATED_SIGNER_SHA256),
            targets = listOf(
                AppTarget(
                    version = MESSENGER_TARGET_VERSION,
                    minSdk = MESSENGER_TARGET_MIN_SDK,
                    description = "Stock builds ${MESSENGER_TARGET_VERSION_CODES.joinToString(", ")} (arm64-v8a)",
                ),
            ),
        ),
    )

    /** Every app the bundle declares, for the checks that cover all of them. */
    fun youtube(): Array<Compatibility> = arrayOf(
        app.morphe.patches.youtube.shared.Constants.COMPATIBILITY_YOUTUBE,
    )

    private const val INSTAGRAM_COLOR = 0xE1306C

    const val INSTAGRAM_PACKAGE = "com.instagram.android"

    /** Original Instagram signing certificate SHA-256 digest (v3.0). */
    const val INSTAGRAM_SIGNER_SHA256 =
        "5f3e50f435583c9ae626302a71f7340044087a7e2c60adacfc254205a993e305"

    /** Meta rotated signing certificate SHA-256 digest for Instagram (v3.1). */
    const val INSTAGRAM_ROTATED_SIGNER_SHA256 =
        "3a10c50c18ba937506c2875e9047be74f8fd8b86fae2ff9feaa50a81fcb4c014"

    const val INSTAGRAM_TARGET_VERSION = "460.0.0.45.74"
    const val INSTAGRAM_TARGET_VERSION_CODE = 386614099
    const val INSTAGRAM_TARGET_MIN_SDK = 28

    fun instagram(): Array<Compatibility> = arrayOf(
        Compatibility(
            name = "Instagram",
            packageName = INSTAGRAM_PACKAGE,
            apkFileType = ApkFileType.APK,
            appIconColor = INSTAGRAM_COLOR,
            signatures = setOf(INSTAGRAM_SIGNER_SHA256, INSTAGRAM_ROTATED_SIGNER_SHA256),
            targets = listOf(
                AppTarget(
                    version = INSTAGRAM_TARGET_VERSION,
                    versionCodes = mapOf(
                        SupportedAbi.ARM64_V8A to INSTAGRAM_TARGET_VERSION_CODE,
                    ),
                    minSdk = INSTAGRAM_TARGET_MIN_SDK,
                ),
            ),
        ),
    )

    /** Every app the bundle declares, for the checks that cover all of them. */
    fun declared(): List<Compatibility> =
        tiktok().toList() + gboard().toList() + facebook().toList() + messenger().toList() +
            instagram().toList() + youtube().toList()
}
