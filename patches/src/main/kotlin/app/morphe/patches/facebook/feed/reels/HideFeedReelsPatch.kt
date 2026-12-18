/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 */
package app.morphe.patches.facebook.feed.reels

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patches.facebook.feed.fillStoryModelStub
import app.morphe.patches.facebook.feed.hook.feedFilterHookPatch
import app.morphe.patches.facebook.feed.isModelEnumAccessor
import app.morphe.patches.facebook.feed.taggedFeedTypeNameMethodOrNull
import app.morphe.patches.facebook.feed.typeNameFingerprint
import app.morphe.patches.facebook.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.facebook.misc.extension.enableStatus
import app.morphe.patches.facebook.misc.extension.facebookExtensionPatch
import app.morphe.patches.facebook.misc.extension.patchLog
import app.morphe.patches.facebook.misc.extension.requireStatusMethod
import app.morphe.patches.facebook.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode

private const val SHOWCASE_UNIT_TYPE = "ShowcaseFeedUnit"
private const val SHOWCASE_STORY_TYPE_FIELD = "showcase_story_type"
private const val SHOWCASE_TYPE_CLASS = "$EXTENSION_PACKAGE/feed/ShowcaseType;"

/**
 * Hides Reels rows and carousels on the Home feed.
 *
 * Installs the shared feed funnel guard ([feedFilterHookPatch]), enables `SettingsStatus.feedReels()`,
 * and binds `ShowcaseType.storyType(Object)` to the `ShowcaseFeedUnit.showcase_story_type` enum
 * accessor when present so showcase-wrapped Reels rows are filtered alongside `FB_SHORTS`,
 * `FB_SHORTS_FALLBACK`, and `END_OF_FEED_REELS` edges.
 */
@Suppress("unused")
val hideFeedReelsPatch = patch(
    name = "Hide Reels in the feed",
    description = "Hides Reels rows and carousels on the Home feed.",
    default = true,
) {
    category("Feed")
    compatibleWith(*AppCompatibilities.facebook())
    dependsOn(settingsPatch, facebookExtensionPatch, feedFilterHookPatch)

    executeBytecode {
        requireStatusMethod("feedReels")
        try {
            bindShowcaseStoryType()
        } catch (moved: PatchException) {
            patchLog.warning("${moved.message}. Category-based Reels filtering stays active.")
        }
        enableStatus("feedReels")
    }
}

private fun BytecodePatchContext.bindShowcaseStoryType() {
    val getTypeName = taggedFeedTypeNameMethodOrNull(SHOWCASE_UNIT_TYPE)
        ?: typeNameFingerprint(SHOWCASE_UNIT_TYPE).methodOrNull
        ?: throw PatchException("No feed unit answers getTypeName() with \"$SHOWCASE_UNIT_TYPE\"")

    val unitClass = classDefByOrNull(getTypeName.definingClass)
        ?: throw PatchException("Missing ShowcaseFeedUnit class ${getTypeName.definingClass}")

    val accessors = unitClass.methods.filter { isModelEnumAccessor(it, SHOWCASE_STORY_TYPE_FIELD) }
    val accessor = accessors.singleOrNull()
        ?: throw PatchException(
            "Expected one $SHOWCASE_STORY_TYPE_FIELD enum accessor on ${unitClass.type}, found ${accessors.size}",
        )

    fillStoryModelStub(SHOWCASE_TYPE_CLASS, "storyType", accessor)
}
