package app.morphe.extension.instagram.stories;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.shared.Utils;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Filters story-tray entries from accounts the user does not follow while keeping own and followed stories.
 */
public final class StrangerStoriesFilter {

    private static final String ADD_TO_STORY_ID = "add_to_story";

    private static final Set<String> SUGGESTED_REEL_TYPES = Set.of(
            "SUGGESTED_USER",
            "SUGGESTED_USER_REEL",
            "SUGGESTED_CREATOR_REEL"
    );

    private static final Set<String> STRANGER_FOLLOW_STATUSES = Set.of(
            "FollowStatusNotFollowing",
            "FollowStatusRequested"
    );

    private StrangerStoriesFilter() {
    }

    public static boolean isEnabled() {
        if (!SettingsStatus.hideStrangerStories()) {
            return false;
        }
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_STRANGER_STORIES.get();
        } catch (Throwable ignored) {
            // Defaults to true to match the opt-in patch selection when Settings is unavailable.
            return true;
        }
    }

    /**
     * Returns a copy of {@code reels} without non-followed / suggested story-tray entries when enabled.
     */
    public static <T> List<T> filterStories(List<T> reels, Object userSession) {
        if (reels == null || reels.isEmpty() || !isEnabled()) {
            return reels;
        }

        List<T> filtered = null;
        int count = reels.size();
        for (int i = 0; i < count; i++) {
            T reel = reels.get(i);
            if (shouldHideStory(reel, userSession)) {
                if (filtered == null) {
                    filtered = new ArrayList<>(count);
                    for (int j = 0; j < i; j++) {
                        filtered.add(reels.get(j));
                    }
                }
            } else if (filtered != null) {
                filtered.add(reel);
            }
        }
        return filtered != null ? filtered : reels;
    }

    static boolean shouldHideStory(Object reel, Object userSession) {
        if (reel == null) {
            return false;
        }
        if (ADD_TO_STORY_ID.equals(readReelId(reel))) {
            return false;
        }
        String ownerId = readReelOwnerId(reel);
        String currentUserId = readSessionUserId(userSession);
        if (ownerId != null && currentUserId != null && Objects.equals(ownerId, currentUserId)) {
            return false;
        }
        if (isSuggestedReelType(readReelType(reel))) {
            return true;
        }
        return isStrangerFollowStatus(readReelFollowStatus(reel));
    }

    static boolean isSuggestedReelType(Enum<?> reelType) {
        return reelType != null && SUGGESTED_REEL_TYPES.contains(reelType.name());
    }

    static boolean isStrangerFollowStatus(Enum<?> followStatus) {
        return followStatus != null && STRANGER_FOLLOW_STATUSES.contains(followStatus.name());
    }

    // Rewritten at patch time by HideStrangerStoriesPatch.
    static String readReelId(Object reel) {
        if (reel instanceof String) {
            return (String) reel;
        }
        return null;
    }

    // Rewritten at patch time by HideStrangerStoriesPatch.
    static String readReelOwnerId(Object reel) {
        if (reel instanceof String) {
            return (String) reel;
        }
        return null;
    }

    // Rewritten at patch time by HideStrangerStoriesPatch.
    static String readSessionUserId(Object userSession) {
        if (userSession instanceof String) {
            return (String) userSession;
        }
        return null;
    }

    // Rewritten at patch time by HideStrangerStoriesPatch.
    static Enum<?> readReelType(Object reel) {
        if (reel instanceof Enum<?>) {
            return (Enum<?>) reel;
        }
        return null;
    }

    // Rewritten at patch time by HideStrangerStoriesPatch.
    static Enum<?> readReelFollowStatus(Object reel) {
        if (reel instanceof Enum<?>) {
            return (Enum<?>) reel;
        }
        return null;
    }
}
