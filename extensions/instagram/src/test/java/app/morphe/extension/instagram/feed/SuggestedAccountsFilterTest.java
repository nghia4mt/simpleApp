package app.morphe.extension.instagram.feed;

import app.morphe.extension.instagram.InstagramHooks;
import app.morphe.extension.instagram.settings.SettingsStatus;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class SuggestedAccountsFilterTest {

    private enum FakeFeedItemType {
        MEDIA,
        AD,
        SUGGESTED_USERS,
        TYA_SUGGESTIONS_IN_FEED_UNIT,
        SUGGESTED_PRODUCERS,
        SUGGESTED_PRODUCERS_V2,
        SUGGESTED_TOP_ACCOUNTS,
        SUGGESTED_BUSINESSES
    }

    @Test
    public void matchesOnlySuggestedAccountFeedItemTypes() {
        assertFalse(SuggestedAccountsFilter.isSuggestedFeedItemType(null));
        assertFalse(SuggestedAccountsFilter.isSuggestedFeedItemType(FakeFeedItemType.MEDIA));
        assertFalse(SuggestedAccountsFilter.isSuggestedFeedItemType(FakeFeedItemType.AD));

        assertTrue(SuggestedAccountsFilter.isSuggestedFeedItemType(FakeFeedItemType.SUGGESTED_USERS));
        assertTrue(SuggestedAccountsFilter.isSuggestedFeedItemType(FakeFeedItemType.TYA_SUGGESTIONS_IN_FEED_UNIT));
        assertTrue(SuggestedAccountsFilter.isSuggestedFeedItemType(FakeFeedItemType.SUGGESTED_PRODUCERS));
        assertTrue(SuggestedAccountsFilter.isSuggestedFeedItemType(FakeFeedItemType.SUGGESTED_PRODUCERS_V2));
        assertTrue(SuggestedAccountsFilter.isSuggestedFeedItemType(FakeFeedItemType.SUGGESTED_TOP_ACCOUNTS));
        assertTrue(SuggestedAccountsFilter.isSuggestedFeedItemType(FakeFeedItemType.SUGGESTED_BUSINESSES));
    }

    @Test
    public void disabledUntilPatchedAndRespectsNullSafety() {
        assertFalse(SettingsStatus.hideSuggestedAccounts());
        assertFalse(SuggestedAccountsFilter.isEnabled());

        Object unit = new Object();
        assertSame(unit, InstagramHooks.filterSuggestedUsersUnit(unit));
        assertSame(unit, InstagramHooks.filterSuggestedFeedItem(unit));
        assertNull(InstagramHooks.filterSuggestedUsersUnit(null));
        assertNull(InstagramHooks.filterSuggestedFeedItem(null));
    }
}
