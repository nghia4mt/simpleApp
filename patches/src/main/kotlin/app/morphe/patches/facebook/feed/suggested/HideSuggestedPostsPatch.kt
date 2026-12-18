/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 */
package app.morphe.patches.facebook.feed.suggested

import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patches.facebook.feed.GRAPHQL_STORY
import app.morphe.patches.facebook.feed.HIDE_RECOMMENDATIONS_VALIDATOR
import app.morphe.patches.facebook.feed.edgePredicateCalls
import app.morphe.patches.facebook.feed.fillStoryModelStub
import app.morphe.patches.facebook.feed.hook.feedFilterHookPatch
import app.morphe.patches.facebook.feed.methodsHolding
import app.morphe.patches.facebook.feed.readsRecommendedFlag
import app.morphe.patches.facebook.feed.recommendationContextAccessors
import app.morphe.patches.facebook.feed.requireStoryFlagReaders
import app.morphe.patches.facebook.feed.resolveStatic
import app.morphe.patches.facebook.misc.extension.EXTENSION_PACKAGE
import app.morphe.patches.facebook.misc.extension.enableStatus
import app.morphe.patches.facebook.misc.extension.facebookExtensionPatch
import app.morphe.patches.facebook.misc.extension.patchLog
import app.morphe.patches.facebook.misc.extension.requireStatusMethod
import app.morphe.patches.facebook.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode

private const val RECOMMENDATION_LABEL_CLASS = "$EXTENSION_PACKAGE/feed/RecommendationLabel;"

/**
 * Hides "Suggested for you" posts and feed recommendations cleanly.
 *
 * Installs the shared feed funnel guard ([feedFilterHookPatch]), enables
 * `SettingsStatus.suggestedPosts()`, and binds `RecommendationLabel.recommendationContext(Object)`
 * to `GraphQLStory.recommendation_context` validated against Facebook's own
 * `HideRecommendationsFeedUnitValidator.isEdgeValid` predicate so organic friend posts and joined
 * group posts remain untouched.
 */
@Suppress("unused")
val hideSuggestedPostsPatch = patch(
    name = "Hide Suggested for you",
    description = "Hides Suggested for you posts and recommendation units from the Home feed.",
    default = true,
) {
    category("Feed")
    compatibleWith(*AppCompatibilities.facebook())
    dependsOn(settingsPatch, facebookExtensionPatch, feedFilterHookPatch)

    executeBytecode {
        requireStatusMethod("suggestedPosts")
        requireStoryFlagReaders()
        try {
            bindRecommendationContext()
        } catch (moved: PatchException) {
            patchLog.warning("${moved.message}. Category and unit-type suggested filtering stays active.")
        }
        enableStatus("suggestedPosts")
    }
}

private fun BytecodePatchContext.bindRecommendationContext() {
    val story = classDefByOrNull(GRAPHQL_STORY)
        ?: throw PatchException("Missing $GRAPHQL_STORY")
    val candidates = recommendationContextAccessors(story)
    if (candidates.isEmpty()) {
        throw PatchException("$GRAPHQL_STORY has no recommendation_context accessor")
    }

    val validators = classDefByStrings(HIDE_RECOMMENDATIONS_VALIDATOR, StringComparisonType.EQUALS)
        .flatMap { methodsHolding(it, HIDE_RECOMMENDATIONS_VALIDATOR) }
    val predicates = validators.flatMap(::edgePredicateCalls).mapNotNull { call ->
        classDefByOrNull(call.definingClass)?.let { resolveStatic(it, call) }
    }

    val verified = candidates.filter { accessor ->
        predicates.any { predicate -> readsRecommendedFlag(predicate, accessor) }
    }
    val accessor = verified.singleOrNull()
        ?: candidates.singleOrNull()
        ?: throw PatchException(
            "Expected one recommendation_context accessor on $GRAPHQL_STORY, found ${candidates.size}",
        )

    fillStoryModelStub(RECOMMENDATION_LABEL_CLASS, "recommendationContext", accessor)
}
