package app.morphe.extension.instagram.feed;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.shared.Utils;
import java.util.Set;

/**
 * Filters "Accounts to follow" / suggested-account recommendation units out of the Instagram home feed.
 */
public final class SuggestedAccountsFilter {

    private static final Set<String> SUGGESTED_FEED_ITEM_TYPES = Set.of(
            "SUGGESTED_USERS",
            "TYA_SUGGESTIONS_IN_FEED_UNIT",
            "SUGGESTED_PRODUCERS",
            "SUGGESTED_PRODUCERS_V2",
            "SUGGESTED_TOP_ACCOUNTS",
            "SUGGESTED_BUSINESSES"
    );

    private SuggestedAccountsFilter() {
    }

    public static boolean isEnabled() {
        if (!SettingsStatus.hideSuggestedAccounts()) {
            return false;
        }
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_SUGGESTED_ACCOUNTS.get();
        } catch (Throwable ignored) {
            // Defaults to true to match the opt-in patch selection when Settings is unavailable.
            return true;
        }
    }

    /**
     * Filters a parsed or cached home-feed item, returning {@code null} when it is an account-suggestion unit.
     */
    public static Object filterFeedItem(Object item) {
        if (item == null || !isEnabled()) {
            return item;
        }
        return isSuggestedFeedItemType(readFeedItemType(item)) ? null : item;
    }

    /**
     * Filters a top-level suggested-users module attached directly to a feed response.
     */
    public static Object filterSuggestedUsersUnit(Object unit) {
        if (unit == null || !isEnabled()) {
            return unit;
        }
        return null;
    }

    static boolean isSuggestedFeedItemType(Enum<?> feedItemType) {
        return feedItemType != null && SUGGESTED_FEED_ITEM_TYPES.contains(feedItemType.name());
    }

    // Rewritten at patch time by HideSuggestedAccountsPatch to read FeedItem.feedItemType.
    static Enum<?> readFeedItemType(Object item) {
        if (item instanceof Enum<?>) {
            return (Enum<?>) item;
        }
        return null;
    }
}
