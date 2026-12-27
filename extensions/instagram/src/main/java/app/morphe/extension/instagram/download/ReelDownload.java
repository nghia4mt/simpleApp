package app.morphe.extension.instagram.download;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.Nullable;

import java.util.ArrayList;

import app.morphe.extension.instagram.InstagramHooks;
import app.morphe.extension.shared.Logger;

/**
 * Runtime hooks for the "Download any reel" patch.
 */
@SuppressWarnings("unused")
public final class ReelDownload {
    private ReelDownload() {
    }

    /** Forces Instagram's download eligibility gate to allow Download when enabled. */
    public static int offer(int originalAllowed) {
        return InstagramHooks.downloadReel() ? 1 : originalAllowed;
    }

    /** Prevents server-side hide flags from suppressing the Download option when enabled. */
    public static int withhold(int originalWithheld) {
        return InstagramHooks.downloadReel() ? 0 : originalWithheld;
    }

    /** Inserts {@code MediaOption$Option.DOWNLOAD} into the reduced reel menu list when missing. */
    public static void addTo(@Nullable ArrayList<Object> list, @Nullable Object downloadOption) {
        if (list == null || downloadOption == null || !InstagramHooks.downloadReel()) {
            return;
        }
        if (!list.contains(downloadOption)) {
            list.add(0, downloadOption);
        }
    }

    /**
     * Handles taps on the Download option in a reel's more menu, saving the reel directly
     * without Instagram's watermarked server flow.
     */
    public static boolean save(@Nullable Object option, @Nullable Object media, @Nullable Activity activity) {
        if (!InstagramHooks.downloadReel() || media == null) {
            return false;
        }
        return saveMedia(media, activity);
    }

    static boolean saveMedia(@Nullable Object media, @Nullable Context context) {
        if (media == null) {
            return false;
        }
        try {
            Object target = InstagramMedia.resolveCarouselPage(media, 0);
            String videoUrl = InstagramMedia.bestVideoUrl(target);
            if (videoUrl != null) {
                String name = InstagramMedia.buildFileName("reel", target, "mp4");
                MediaDownloader.download(context, videoUrl, MediaDownloader.MediaKind.VIDEO, name);
                return true;
            }
            String imageUrl = InstagramMedia.bestImageUrl(target);
            if (imageUrl != null) {
                String name = InstagramMedia.buildFileName("reel", target, "jpg");
                MediaDownloader.download(context, imageUrl, MediaDownloader.MediaKind.IMAGE, name);
                return true;
            }
        } catch (Throwable failure) {
            Logger.printException(() -> "ReelDownload: failed extracting reel media", failure);
        }
        return false;
    }
}
