/*
 * Copyright 2026 Morphe.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.patches.components;

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;

import app.morphe.extension.shared.ByteTrieSearch;

/**
 * Pure matching rules for YouTube Shorts feed components, shared by {@link ShortsFilter}
 * and unit tests without Android runtime dependencies.
 */
final class ShortsFeedMatchers {

    /**
     * Shorts of a channel, on its Home and Shorts tabs, whose Shorts lockup also contains
     * {@link #MODERN_FEED_LOCKUP_PATH}. Search results and playlists can use it too.
     */
    static final String CHANNEL_SHORTS_IDENTIFIER = "shorts_pivot_item";

    /**
     * Videos of the modern home feed layout. The Shorts tab of a channel uses the same element.
     */
    static final String MODERN_FEED_LOCKUP_PATH = "lockup.e";

    /**
     * Browse ID prefix and exact length of YouTube channel pages (e.g. {@code UC_x5XG1OV2P6uZZ5FSM9Ttw}).
     */
    static final String CHANNEL_BROWSE_ID_PREFIX = "UC";
    static final int CHANNEL_BROWSE_ID_LENGTH = 24;

    /**
     * Browse ID prefix of playlists, such as Saved Shorts.
     */
    static final String PLAYLIST_BROWSE_ID_PREFIX = "VL";

    /**
     * Modern Shorts lockup element prefix (covers both {@code shorts_lockup.e} and
     * {@code shorts_lockup_cell.e} when rendered as standalone elements).
     */
    static final String SHORTS_LOCKUP_IDENTIFIER = "shorts_lockup";

    /**
     * Element identifiers that exclusively represent Shorts shelves, grids, cells, or lockups.
     */
    static final String[] SHORTS_IDENTIFIERS = {
            "shorts_shelf",
            "inline_shorts",
            "shorts_grid",
            "shorts_video_cell",
            SHORTS_LOCKUP_IDENTIFIER
    };

    /**
     * Horizontal shelf identifiers whose items may be Shorts in the modern home feed layout.
     */
    static final String[] HORIZONTAL_SHELF_IDENTIFIERS = {
            "horizontal_shelf.e",
            "horizontal_shelf_slots.e"
    };

    /**
     * Videos of the feed and search that can be Shorts.
     */
    static final String[] SHORTS_COMPACT_FEED_VIDEO_PATHS = {
            // Shorts that appear in the feed/search when the device is using tablet layout.
            "compact_video.e",
            // 'video_lockup_with_attachment.e' is shown instead of 'compact_video.e' for some users.
            "video_lockup_with_attachment.e",
            // Search results that appear in a horizontal shelf.
            "video_card.e",
            // Videos of the modern home feed layout.
            MODERN_FEED_LOCKUP_PATH
    };

    /**
     * Thumbnail URLs and canonical element keys that identify Shorts in generic feed/shelf buffers.
     */
    static final String[] SHORTS_COMPACT_FEED_VIDEO_BUFFER_MARKERS = {
            "/frame0.jpg",
            "/frame0.webp",
            "/oardefault.jpg", // Vertical orientation video.
            "/oardefault.webp",
            "/oar1.jpg",
            "/oar1.webp",
            "/oar2.jpg",
            "/oar2.webp",
            "/oar3.jpg",
            "/oar3.webp",
            "shorts-shelf-item-",
            "history-shorts-shelf-item"
    };

    /**
     * Thumbnails exclusive to regular videos (never used by Shorts), used to keep mixed shelves visible.
     */
    static final String[] REGULAR_VIDEO_THUMBNAIL_MARKERS = {
            "/mqdefault.jpg",
            "/mqdefault.webp"
    };

    /**
     * Strict icon/key markers unique to Shorts shelf headers (never present on regular shelf headers).
     */
    static final String[] SHORTS_SHELF_HEADER_BUFFER_MARKERS = {
            "youtube_shorts",
            "shorts_logo",
            "shorts_shelf",
            "shorts-shelf",
            "shorts_header"
    };

    private ShortsFeedMatchers() {
    }

    static ByteTrieSearch createShortsBufferSearch() {
        return new ByteTrieSearch(ByteTrieSearch.convertStringsToBytes(SHORTS_COMPACT_FEED_VIDEO_BUFFER_MARKERS));
    }

    static ByteTrieSearch createRegularVideoThumbnailSearch() {
        return new ByteTrieSearch(ByteTrieSearch.convertStringsToBytes(REGULAR_VIDEO_THUMBNAIL_MARKERS));
    }

    static ByteTrieSearch createShortsShelfHeaderSearch() {
        return new ByteTrieSearch(ByteTrieSearch.convertStringsToBytes(SHORTS_SHELF_HEADER_BUFFER_MARKERS));
    }

    /**
     * @return If a generic modern lockup element buffer strictly represents a Short
     *         (contains Shorts markers and does NOT contain regular video thumbnail markers).
     */
    static boolean isStrictShortsLockupBuffer(byte[] buffer,
                                              ByteTrieSearch shortsBuffer,
                                              ByteTrieSearch regularVideoThumbnailBuffer) {
        return shortsBuffer.matches(buffer) && !regularVideoThumbnailBuffer.matches(buffer);
    }

    static boolean isChannelBrowseId(@Nullable String browseId) {
        return browseId != null
                && browseId.length() == CHANNEL_BROWSE_ID_LENGTH
                && browseId.startsWith(CHANNEL_BROWSE_ID_PREFIX);
    }

    static boolean isPlaylistBrowseId(@Nullable String browseId) {
        return browseId != null && browseId.startsWith(PLAYLIST_BROWSE_ID_PREFIX);
    }

    static boolean isChannelShortsPath(CharSequence path) {
        return startsWith(path, CHANNEL_SHORTS_IDENTIFIER);
    }

    static boolean isNestedComponent(CharSequence path, int identifierLength) {
        return indexOf(path, ".e", identifierLength) >= 0;
    }

    static boolean isNestedCompactFeedVideo(CharSequence path) {
        int matchStart = indexOfFirstFound(path, SHORTS_COMPACT_FEED_VIDEO_PATHS);
        if (matchStart < 0) {
            return false;
        }
        int nameEnd = indexOf(path, ".e", matchStart);
        return nameEnd >= 0 && indexOf(path, ".e", nameEnd + 2) >= 0;
    }

    static boolean isShortsOnlyHorizontalShelf(String identifier,
                                               CharSequence path,
                                               byte[] buffer,
                                               int contentIndex,
                                               ByteTrieSearch shortsBuffer,
                                               ByteTrieSearch regularVideoThumbnailBuffer) {
        return contentIndex == 0
                && !isNestedComponent(path, identifier.length())
                && shortsBuffer.matches(buffer)
                && !regularVideoThumbnailBuffer.matches(buffer);
    }

    static boolean isShortsNotificationEndpointBytes(byte[] endpointBytes) {
        return new String(endpointBytes, StandardCharsets.ISO_8859_1).contains("/shorts/");
    }

    private static boolean startsWith(CharSequence text, String prefix) {
        int prefixLength = prefix.length();
        if (text.length() < prefixLength) {
            return false;
        }
        for (int i = 0; i < prefixLength; i++) {
            if (text.charAt(i) != prefix.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static int indexOf(CharSequence text, String pattern, int fromIndex) {
        int textLength = text.length();
        int patternLength = pattern.length();
        int start = Math.max(0, fromIndex);
        if (patternLength == 0) {
            return start <= textLength ? start : -1;
        }
        int maxStart = textLength - patternLength;
        char first = pattern.charAt(0);
        outer:
        for (int i = start; i <= maxStart; i++) {
            if (text.charAt(i) != first) {
                continue;
            }
            for (int j = 1; j < patternLength; j++) {
                if (text.charAt(i + j) != pattern.charAt(j)) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static int indexOfFirstFound(CharSequence text, String[] patterns) {
        for (String pattern : patterns) {
            int index = indexOf(text, pattern, 0);
            if (index >= 0) {
                return index;
            }
        }
        return -1;
    }
}
