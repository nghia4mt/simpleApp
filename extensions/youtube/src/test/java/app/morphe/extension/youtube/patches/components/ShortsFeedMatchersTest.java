package app.morphe.extension.youtube.patches.components;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import app.morphe.extension.shared.ByteTrieSearch;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ShortsFeedMatchersTest {

    private final ByteTrieSearch shortsBuffer = ShortsFeedMatchers.createShortsBufferSearch();
    private final ByteTrieSearch regularThumbnailBuffer = ShortsFeedMatchers.createRegularVideoThumbnailSearch();

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    @Test
    public void shortsIdentifiersIncludeModernShortsLockupsAndShelves() {
        var ids = Arrays.asList(ShortsFeedMatchers.SHORTS_IDENTIFIERS);
        assertTrue(ids.contains("shorts_shelf"));
        assertTrue(ids.contains("inline_shorts"));
        assertTrue(ids.contains("shorts_grid"));
        assertTrue(ids.contains("shorts_video_cell"));
        assertTrue(ids.contains("shorts_lockup"));

        // Channel Shorts use shorts_pivot_item as identifier and must stay separate.
        for (String pattern : ids) {
            assertFalse("shorts_pivot_item.eml-js".contains(pattern));
            assertFalse("lockup.e-w".contains(pattern));
            assertFalse("video_lockup_with_attachment.eml-fe".contains(pattern));
            assertFalse("compact_video.eml-fe".contains(pattern));
        }
    }

    @Test
    public void horizontalShelfIdentifiersCoverClassicAndSlotsTemplates() {
        var shelves = Arrays.asList(ShortsFeedMatchers.HORIZONTAL_SHELF_IDENTIFIERS);
        assertTrue(shelves.contains("horizontal_shelf.e"));
        assertTrue(shelves.contains("horizontal_shelf_slots.e"));
    }

    @Test
    public void detectsShortsThumbnailsInJpgWebpAndCanonicalKeys() {
        assertTrue(shortsBuffer.matches(bytes("https://i.ytimg.com/vi/abc12345678/oardefault.jpg")));
        assertTrue(shortsBuffer.matches(bytes("https://i.ytimg.com/vi_webp/abc12345678/oardefault.webp")));
        assertTrue(shortsBuffer.matches(bytes("https://i.ytimg.com/vi_webp/abc12345678/oar1.webp")));
        assertTrue(shortsBuffer.matches(bytes("https://i.ytimg.com/vi_webp/abc12345678/oar2.webp")));
        assertTrue(shortsBuffer.matches(bytes("https://i.ytimg.com/vi_webp/abc12345678/oar3.webp")));
        assertTrue(shortsBuffer.matches(bytes("https://i.ytimg.com/vi_webp/abc12345678/frame0.webp")));
        assertTrue(shortsBuffer.matches(bytes("key:shorts-shelf-item-abc12345678|https://i.ytimg.com/vi/abc12345678/hqdefault.jpg")));
        assertTrue(shortsBuffer.matches(bytes("history-shorts-shelf-item|https://i.ytimg.com/vi/abc12345678/hqdefault.jpg")));
    }

    @Test
    public void preservesRegularVideosLiveStreamsAndPlaylists() {
        assertFalse(shortsBuffer.matches(bytes("https://i.ytimg.com/vi/abc12345678/hqdefault.jpg")));
        assertFalse(shortsBuffer.matches(bytes("https://i.ytimg.com/vi_webp/abc12345678/hq720.webp")));
        assertFalse(shortsBuffer.matches(bytes("https://i.ytimg.com/vi/abc12345678/mqdefault.jpg")));
        assertFalse(shortsBuffer.matches(bytes("https://i.ytimg.com/vi_webp/abc12345678/mqdefault.webp")));
        assertFalse(shortsBuffer.matches(bytes("https://i.ytimg.com/vi/abc12345678/maxresdefault.jpg")));
        assertFalse(shortsBuffer.matches(bytes("https://i.ytimg.com/vi/abc12345678/hqdefault_live.jpg")));
        assertFalse(shortsBuffer.matches(bytes("https://i.ytimg.com/vi_webp/abc12345678/mqdefault_live.webp")));
        assertFalse(shortsBuffer.matches(bytes("playlist_card|VLPL12345|https://i.ytimg.com/vi/abc12345678/sddefault.jpg")));
    }

    @Test
    public void filtersShortsOnlyHorizontalShelvesAndPreservesRegularOrMixedShelves() {
        byte[] shortsOnlyJpg = bytes("horizontal_shelf_slots.eml-js|https://i.ytimg.com/vi/aaa11111111/oardefault.jpg");
        byte[] shortsOnlyWebp = bytes("horizontal_shelf.eml-js|https://i.ytimg.com/vi_webp/aaa11111111/oar2.webp");
        byte[] shortsOnlyKey = bytes("horizontal_shelf_slots.eml-js|shorts-shelf-item-aaa11111111|hqdefault.jpg");
        byte[] mixedJpg = bytes("horizontal_shelf_slots.eml-js|/oardefault.jpg|/mqdefault.jpg");
        byte[] mixedWebp = bytes("horizontal_shelf.eml-js|/oardefault.webp|/mqdefault.webp");
        byte[] regularOnly = bytes("horizontal_shelf_slots.eml-js|/hq720.jpg|/mqdefault.jpg");

        assertTrue(ShortsFeedMatchers.isShortsOnlyHorizontalShelf(
                "horizontal_shelf_slots.eml-js", "horizontal_shelf_slots.eml-js|",
                shortsOnlyJpg, 0, shortsBuffer, regularThumbnailBuffer));
        assertTrue(ShortsFeedMatchers.isShortsOnlyHorizontalShelf(
                "horizontal_shelf.eml-js", "horizontal_shelf.eml-js|",
                shortsOnlyWebp, 0, shortsBuffer, regularThumbnailBuffer));
        assertTrue(ShortsFeedMatchers.isShortsOnlyHorizontalShelf(
                "horizontal_shelf_slots.eml-js", "horizontal_shelf_slots.eml-js|",
                shortsOnlyKey, 0, shortsBuffer, regularThumbnailBuffer));

        // Mixed shelves and ordinary shelves must NOT be hidden as a whole.
        assertFalse(ShortsFeedMatchers.isShortsOnlyHorizontalShelf(
                "horizontal_shelf_slots.eml-js", "horizontal_shelf_slots.eml-js|",
                mixedJpg, 0, shortsBuffer, regularThumbnailBuffer));
        assertFalse(ShortsFeedMatchers.isShortsOnlyHorizontalShelf(
                "horizontal_shelf.eml-js", "horizontal_shelf.eml-js|",
                mixedWebp, 0, shortsBuffer, regularThumbnailBuffer));
        assertFalse(ShortsFeedMatchers.isShortsOnlyHorizontalShelf(
                "horizontal_shelf_slots.eml-js", "horizontal_shelf_slots.eml-js|",
                regularOnly, 0, shortsBuffer, regularThumbnailBuffer));

        // Nested components inside a shelf are not treated as the shelf root.
        assertFalse(ShortsFeedMatchers.isShortsOnlyHorizontalShelf(
                "horizontal_shelf_slots.eml-js", "horizontal_shelf_slots.eml-js|lockup.e|",
                shortsOnlyJpg, 0, shortsBuffer, regularThumbnailBuffer));
    }

    @Test
    public void distinguishesChannelShortsChannelPagesAndSavedShortsPlaylists() {
        assertTrue(ShortsFeedMatchers.isChannelShortsPath("shorts_pivot_item.eml-js|shorts_lockup.e|"));
        assertTrue(ShortsFeedMatchers.isChannelShortsPath(new StringBuilder("shorts_pivot_item.eml-js|shorts_lockup.e|")));
        assertFalse(ShortsFeedMatchers.isChannelShortsPath("lockup.e-w|"));
        assertFalse(ShortsFeedMatchers.isChannelShortsPath("shorts_lockup_cell.eml-js|"));

        assertTrue(ShortsFeedMatchers.isPlaylistBrowseId("VLSS"));
        assertTrue(ShortsFeedMatchers.isPlaylistBrowseId("VLPL1234567890"));
        assertFalse(ShortsFeedMatchers.isPlaylistBrowseId("FEwhat_to_watch"));
        assertFalse(ShortsFeedMatchers.isPlaylistBrowseId("FEsubscriptions"));
        assertFalse(ShortsFeedMatchers.isPlaylistBrowseId("FEhistory"));
        assertFalse(ShortsFeedMatchers.isPlaylistBrowseId("UC_x5XG1OV2P6uZZ5FSM9Ttw"));
        assertFalse(ShortsFeedMatchers.isPlaylistBrowseId(null));

        // Channel browse IDs are exactly 24 characters starting with "UC".
        assertTrue(ShortsFeedMatchers.isChannelBrowseId("UC_x5XG1OV2P6uZZ5FSM9Ttw"));
        assertTrue(ShortsFeedMatchers.isChannelBrowseId("UC0123456789abcdefABCDEF"));
        assertFalse(ShortsFeedMatchers.isChannelBrowseId("UC_too_short"));
        assertFalse(ShortsFeedMatchers.isChannelBrowseId("UC_x5XG1OV2P6uZZ5FSM9TtwX"));
        assertFalse(ShortsFeedMatchers.isChannelBrowseId("uc_x5XG1OV2P6uZZ5FSM9Ttw"));
        assertFalse(ShortsFeedMatchers.isChannelBrowseId("VLPL12345678901234567890"));
        assertFalse(ShortsFeedMatchers.isChannelBrowseId("FEwhat_to_watch"));
        assertFalse(ShortsFeedMatchers.isChannelBrowseId(""));
        assertFalse(ShortsFeedMatchers.isChannelBrowseId(null));
    }

    @Test
    public void detectsNestedCompactFeedVideoComponents() {
        assertFalse(ShortsFeedMatchers.isNestedCompactFeedVideo("lockup.e-w|"));
        assertFalse(ShortsFeedMatchers.isNestedCompactFeedVideo(new StringBuilder("lockup.e-w|")));
        assertFalse(ShortsFeedMatchers.isNestedCompactFeedVideo("video_lockup_with_attachment.eml-fe|123|CellType|"));
        assertTrue(ShortsFeedMatchers.isNestedCompactFeedVideo("lockup.e-w|thumbnail.e|"));
        assertTrue(ShortsFeedMatchers.isNestedCompactFeedVideo(new StringBuilder("lockup.e-w|thumbnail.e|")));
        assertTrue(ShortsFeedMatchers.isNestedCompactFeedVideo("video_lockup_with_attachment.eml-fe|metadata.e|"));

        assertFalse(ShortsFeedMatchers.isNestedComponent(new StringBuilder("shorts_shelf.e|"), "shorts_shelf.e".length()));
        assertTrue(ShortsFeedMatchers.isNestedComponent(new StringBuilder("shorts_shelf.e|child.e|"), "shorts_shelf.e".length()));
    }

    @Test
    public void detectsShortsNotificationUrlsWithoutMatchingRegularWatchUrls() {
        assertTrue(ShortsFeedMatchers.isShortsNotificationEndpointBytes(bytes("https://youtube.com/shorts/abc12345678")));
        assertFalse(ShortsFeedMatchers.isShortsNotificationEndpointBytes(bytes("https://youtube.com/watch?v=abc12345678")));
    }

    @Test
    public void detectsStrictShortsShelfHeaderMarkersOnly() {
        ByteTrieSearch headerSearch = ShortsFeedMatchers.createShortsShelfHeaderSearch();
        assertTrue(headerSearch.matches(bytes("icon:youtube_shorts_outline")));
        assertTrue(headerSearch.matches(bytes("shorts_logo_badge")));
        assertTrue(headerSearch.matches(bytes("shorts_shelf_header")));
        assertTrue(headerSearch.matches(bytes("key:shorts-shelf-title")));
        assertTrue(headerSearch.matches(bytes("shorts_header_view")));

        assertFalse(headerSearch.matches(bytes("Breaking news")));
        assertFalse(headerSearch.matches(bytes("History")));
        assertFalse(headerSearch.matches(bytes("Playlists")));
        assertFalse(headerSearch.matches(bytes("Watch later")));
        assertFalse(headerSearch.matches(bytes("Playables")));
        assertFalse(headerSearch.matches(bytes("Podcasts")));
    }

    @Test
    public void strictShortsLockupBufferAcceptsShortsAndRejectsRegularOrMixed() {
        assertTrue(ShortsFeedMatchers.isStrictShortsLockupBuffer(
                bytes("https://i.ytimg.com/vi/abc12345678/oardefault.jpg"),
                shortsBuffer, regularThumbnailBuffer));
        assertTrue(ShortsFeedMatchers.isStrictShortsLockupBuffer(
                bytes("https://i.ytimg.com/vi_webp/abc12345678/oar1.webp"),
                shortsBuffer, regularThumbnailBuffer));
        assertTrue(ShortsFeedMatchers.isStrictShortsLockupBuffer(
                bytes("shorts-shelf-item-abc12345678"),
                shortsBuffer, regularThumbnailBuffer));

        assertFalse(ShortsFeedMatchers.isStrictShortsLockupBuffer(
                bytes("https://i.ytimg.com/vi/abc12345678/hqdefault.jpg"),
                shortsBuffer, regularThumbnailBuffer));
        assertFalse(ShortsFeedMatchers.isStrictShortsLockupBuffer(
                bytes("https://i.ytimg.com/vi/abc12345678/hqdefault_live.jpg"),
                shortsBuffer, regularThumbnailBuffer));
        assertFalse(ShortsFeedMatchers.isStrictShortsLockupBuffer(
                bytes("playlist|VLPL12345|https://i.ytimg.com/vi/abc12345678/sddefault.jpg"),
                shortsBuffer, regularThumbnailBuffer));
        assertFalse(ShortsFeedMatchers.isStrictShortsLockupBuffer(
                bytes("/oardefault.jpg|/mqdefault.jpg"),
                shortsBuffer, regularThumbnailBuffer));
        assertFalse(ShortsFeedMatchers.isStrictShortsLockupBuffer(
                bytes("/oar2.webp|/mqdefault.webp"),
                shortsBuffer, regularThumbnailBuffer));
    }
}
