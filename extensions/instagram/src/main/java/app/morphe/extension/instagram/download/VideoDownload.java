package app.morphe.extension.instagram.download;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.instagram.InstagramHooks;
import app.morphe.extension.shared.Logger;

/**
 * Runtime hooks for the "Download any video" patch (feed posts and carousels).
 */
@SuppressWarnings("unused")
public final class VideoDownload {
    private VideoDownload() {
    }

    /** Allows Download on your own feed posts when enabled and downloadable media exists. */
    public static int ownPost(int originalAllowed, @Nullable Object menuHelper) {
        return InstagramHooks.downloadVideo() && hasDownloadableMedia(menuHelper) ? 1 : originalAllowed;
    }

    /** Keeps Instagram's own-post Download row inside the overflow menu rather than share sheet. */
    public static int ownPostRow(int originalFlag, @Nullable Object menuHelper) {
        return InstagramHooks.downloadVideo() && hasDownloadableMedia(menuHelper) ? 0 : originalFlag;
    }

    /** Adds Instagram's Download row to anyone else's feed post overflow menu when enabled. */
    public static void offer(@Nullable Object menuHelper, @Nullable ArrayList<Object> rows) {
        if (menuHelper == null || rows == null || !InstagramHooks.downloadVideo()) {
            return;
        }
        if (hasDownloadableMedia(menuHelper)) {
            InstagramMedia.addDownloadRow(menuHelper, rows);
        }
    }

    /** Keeps {@code MediaOption$Option.DOWNLOAD} at the front of the short feed menu's option list. */
    @NonNull
    public static List<Object> allow(@Nullable List<Object> list, @Nullable Object downloadOption) {
        if (list == null) {
            ArrayList<Object> out = new ArrayList<>();
            if (downloadOption != null && InstagramHooks.downloadVideo()) {
                out.add(downloadOption);
            }
            return out;
        }
        if (downloadOption == null || !InstagramHooks.downloadVideo() || list.contains(downloadOption)) {
            return list;
        }
        ArrayList<Object> extended = new ArrayList<>(list.size() + 1);
        extended.add(downloadOption);
        extended.addAll(list);
        return extended;
    }

    /** Handles a tap on Download in a feed post's overflow menu. */
    public static boolean save(@Nullable Object media, @Nullable Object itemState, @Nullable Activity activity) {
        if (!InstagramHooks.downloadVideo() || media == null) {
            return false;
        }
        return savePostMedia(media, itemState, activity);
    }

    static boolean savePostMedia(@Nullable Object media, @Nullable Object itemState, @Nullable Context context) {
        if (media == null) {
            return false;
        }
        try {
            int pageIndex = itemState != null ? InstagramMedia.carouselIndex(itemState) : 0;
            Object target = InstagramMedia.resolveCarouselPage(media, pageIndex);
            String videoUrl = InstagramMedia.bestVideoUrl(target);
            if (videoUrl != null) {
                MediaDownloader.download(
                        context,
                        videoUrl,
                        MediaDownloader.MediaKind.VIDEO,
                        InstagramMedia.buildFileName("video", target, "mp4")
                );
                return true;
            }
            String imageUrl = InstagramMedia.bestImageUrl(target);
            if (imageUrl != null) {
                MediaDownloader.download(
                        context,
                        imageUrl,
                        MediaDownloader.MediaKind.IMAGE,
                        InstagramMedia.buildFileName("post", target, "jpg")
                );
                return true;
            }
        } catch (Throwable failure) {
            Logger.printException(() -> "VideoDownload: failed extracting feed post media", failure);
        }
        return false;
    }

    static boolean hasDownloadableMedia(@Nullable Object menuHelper) {
        if (menuHelper == null) {
            return false;
        }
        try {
            Object media = InstagramMedia.feedMenuMedia(menuHelper);
            if (media == null) {
                return false;
            }
            Object state = InstagramMedia.feedMenuItemState(menuHelper);
            int pageIndex = state != null ? InstagramMedia.carouselIndex(state) : 0;
            Object target = InstagramMedia.resolveCarouselPage(media, pageIndex);
            return InstagramMedia.bestVideoUrl(target) != null || InstagramMedia.bestImageUrl(target) != null;
        } catch (Throwable failure) {
            return false;
        }
    }
}
