package app.morphe.extension.instagram.stories;

import app.morphe.extension.instagram.InstagramHooks;
import app.morphe.extension.instagram.settings.SettingsStatus;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class StrangerStoriesFilterTest {

    private enum FakeReelType {
        USER_REEL,
        EMPTY_STORY_STATE_REEL,
        SUGGESTED_USER,
        SUGGESTED_USER_REEL,
        SUGGESTED_CREATOR_REEL
    }

    private enum FakeFollowStatus {
        FollowStatusFollowing,
        FollowStatusNotFollowing,
        FollowStatusRequested,
        FollowStatusUnknown,
        FollowStatusFetching
    }

    @Test
    public void classifiesSuggestedReelTypesAndStrangerFollowStatuses() {
        assertFalse(StrangerStoriesFilter.isSuggestedReelType(null));
        assertFalse(StrangerStoriesFilter.isSuggestedReelType(FakeReelType.USER_REEL));
        assertFalse(StrangerStoriesFilter.isSuggestedReelType(FakeReelType.EMPTY_STORY_STATE_REEL));
        assertTrue(StrangerStoriesFilter.isSuggestedReelType(FakeReelType.SUGGESTED_USER));
        assertTrue(StrangerStoriesFilter.isSuggestedReelType(FakeReelType.SUGGESTED_USER_REEL));
        assertTrue(StrangerStoriesFilter.isSuggestedReelType(FakeReelType.SUGGESTED_CREATOR_REEL));

        assertFalse(StrangerStoriesFilter.isStrangerFollowStatus(null));
        assertFalse(StrangerStoriesFilter.isStrangerFollowStatus(FakeFollowStatus.FollowStatusFollowing));
        assertFalse(StrangerStoriesFilter.isStrangerFollowStatus(FakeFollowStatus.FollowStatusUnknown));
        assertFalse(StrangerStoriesFilter.isStrangerFollowStatus(FakeFollowStatus.FollowStatusFetching));
        assertTrue(StrangerStoriesFilter.isStrangerFollowStatus(FakeFollowStatus.FollowStatusNotFollowing));
        assertTrue(StrangerStoriesFilter.isStrangerFollowStatus(FakeFollowStatus.FollowStatusRequested));
    }

    @Test
    public void preservesOwnAndFollowedOrUnpatchedListsSafely() {
        assertFalse(SettingsStatus.hideStrangerStories());
        assertFalse(StrangerStoriesFilter.isEnabled());

        assertNull(InstagramHooks.filterStrangerStories(null, null));
        List<Object> empty = Collections.emptyList();
        assertSame(empty, InstagramHooks.filterStrangerStories(empty, null));

        List<String> reels = Arrays.asList("add_to_story", "followed_friend");
        assertSame(reels, InstagramHooks.filterStrangerStories(reels, null));
        assertFalse(StrangerStoriesFilter.shouldHideStory(null, null));
        assertFalse(StrangerStoriesFilter.shouldHideStory("add_to_story", null));
    }
}
