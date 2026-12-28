package app.morphe.extension.instagram;

import android.content.Context;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.Nullable;

import java.util.List;

import app.morphe.extension.instagram.feed.SuggestedAccountsFilter;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.stories.StrangerStoriesFilter;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Lightweight, BaseSettings-free entry points for Instagram bytecode hooks.
 * <p>
 * Intentionally holds no {@code Setting} static fields so early calls before
 * {@link Utils#setContext(Context)} completes never trigger {@code BaseSettings.<clinit>()}
 * prematurely.
 */
@SuppressWarnings("unused")
public final class InstagramHooks {
    static volatile boolean homeFeedFiltered;

    private InstagramHooks() {
    }

    /**
     * Initializes the shared extension context during Instagram startup.
     * Safe to invoke before {@code BaseSettings} is loaded and in secondary processes.
     */
    public static void initContext(@Nullable Context context) {
        if (context == null) {
            return;
        }
        try {
            Utils.setContext(context);
        } catch (Throwable failure) {
            Logger.printException(() -> "InstagramHooks: failed to initialize Instagram context", failure);
        }
    }

    /** Returns true when FLAG_SECURE screenshot protection should be stripped. */
    public static boolean allowScreenshots() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.ALLOW_SCREENSHOTS.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /**
     * Stand-in for {@link Window#setFlags(int, int)} that clears {@code FLAG_SECURE} from
     * {@code flags} while screenshot bypass is enabled, keeping {@code mask} intact so an
     * active secure flag on the window is also cleared.
     */
    public static void setWindowFlags(@Nullable Window window, int flags, int mask) {
        if (window == null) {
            return;
        }
        int effectiveFlags = allowScreenshots() ? (flags & ~WindowManager.LayoutParams.FLAG_SECURE) : flags;
        window.setFlags(effectiveFlags, mask);
    }

    /**
     * Stand-in for {@link Window#addFlags(int)} that strips {@code FLAG_SECURE} while
     * screenshot bypass is enabled.
     */
    public static void addWindowFlags(@Nullable Window window, int flags) {
        if (window == null) {
            return;
        }
        int effectiveFlags = allowScreenshots() ? (flags & ~WindowManager.LayoutParams.FLAG_SECURE) : flags;
        window.addFlags(effectiveFlags);
    }

    /** Returns true when Home feed items should be filtered out. */
    public static boolean hideHomeFeed() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.HIDE_HOME_FEED.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /**
     * Filters an item read for the Home feed. Returns {@code null} while Home feed hiding
     * is enabled so both the network response parser and cached feed reader skip it cleanly.
     */
    @Nullable
    public static Object filterHomeFeedItem(@Nullable Object item) {
        if (item == null) {
            return null;
        }
        if (!hideHomeFeed()) {
            return item;
        }
        if (!homeFeedFiltered) {
            homeFeedFiltered = true;
            Logger.printDebug(() -> "InstagramHooks: filtering Home feed items");
        }
        return null;
    }

    /**
     * Guards indexed list insertions (such as "New posts for you" at index 1) when Home feed
     * filtering leaves the list shorter than the target index.
     */
    public static void safeIndexedInsert(@Nullable List<Object> list, int index, @Nullable Object element) {
        if (list == null) {
            return;
        }
        int size = list.size();
        if (index > size && size == 0 && hideHomeFeed()) {
            return;
        }
        int clamped = Math.max(0, Math.min(index, size));
        list.add(clamped, element);
    }

    /**
     * Clears the "has next page" flag on an emptied Home feed so Instagram renders its empty
     * state instead of keeping an infinite loading shimmer.
     */
    public static int feedHasNextPage(int hasMore) {
        if (hasMore == 0 || !homeFeedFiltered) {
            return hasMore;
        }
        return hideHomeFeed() ? 0 : hasMore;
    }

    /** Returns true when reel downloading is enabled. */
    public static boolean downloadReel() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.DOWNLOAD_REEL.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /** Returns true when story downloading is enabled. */
    public static boolean downloadStory() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.DOWNLOAD_STORY.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /** Returns true when feed video/media downloading is enabled. */
    public static boolean downloadVideo() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.DOWNLOAD_VIDEO.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /** Returns true when DM voice message downloading is enabled. */
    public static boolean downloadVoiceMessages() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.DOWNLOAD_VOICE_MESSAGES.get();
        } catch (Throwable failure) {
            return true;
        }
    }

    /**
     * Filters out "Accounts to follow" / suggested-account recommendation feed items when enabled.
     */
    @Nullable
    public static Object filterSuggestedFeedItem(@Nullable Object item) {
        return SuggestedAccountsFilter.filterFeedItem(item);
    }

    /**
     * Filters out top-level "suggested_users" feed response modules when enabled.
     */
    @Nullable
    public static Object filterSuggestedUsersUnit(@Nullable Object unit) {
        return SuggestedAccountsFilter.filterSuggestedUsersUnit(unit);
    }

    /**
     * Filters out story-tray entries from accounts the user does not follow while keeping own and followed stories.
     */
    @Nullable
    public static <T> List<T> filterStrangerStories(@Nullable List<T> reels, @Nullable Object userSession) {
        return StrangerStoriesFilter.filterStories(reels, userSession);
    }
}
