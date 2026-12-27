package app.morphe.extension.instagram.download;

import android.content.DialogInterface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.List;

import app.morphe.extension.instagram.InstagramHooks;
import app.morphe.extension.shared.Logger;

/**
 * Runtime hooks for the "Download any story" patch.
 */
@SuppressWarnings("unused")
public final class StoryDownload {
    static final String DOWNLOAD_LABEL = "Download";
    private static volatile WeakReference<Object> activeMenuRef = new WeakReference<>(null);

    private StoryDownload() {
    }

    /** Records the story overflow helper currently building its menu labels. */
    public static void building(@Nullable Object menuHelper) {
        if (menuHelper != null) {
            activeMenuRef = new WeakReference<>(menuHelper);
        }
    }

    /** Appends {@code "Download"} to a story menu's label array when enabled. */
    @NonNull
    public static CharSequence[] labels(@Nullable CharSequence[] items) {
        if (items == null) {
            return InstagramHooks.downloadStory() ? new CharSequence[]{DOWNLOAD_LABEL} : new CharSequence[0];
        }
        if (!InstagramHooks.downloadStory() || containsDownload(items)) {
            return items;
        }
        CharSequence[] extended = new CharSequence[items.length + 1];
        System.arraycopy(items, 0, extended, 0, items.length);
        extended[items.length] = DOWNLOAD_LABEL;
        return extended;
    }

    /** Appends {@code "Download"} to a story/highlight menu's label list when enabled. */
    public static void labelList(@Nullable List<CharSequence> items) {
        if (items == null || !InstagramHooks.downloadStory()) {
            return;
        }
        for (CharSequence existing : items) {
            if (existing != null && DOWNLOAD_LABEL.contentEquals(existing)) {
                return;
            }
        }
        items.add(DOWNLOAD_LABEL);
    }

    /** Handles a tap on {@code "Download"} in a story overflow menu. */
    public static boolean save(@Nullable CharSequence label, @Nullable Object menuHelper) {
        if (!InstagramHooks.downloadStory() || label == null || !DOWNLOAD_LABEL.contentEquals(label)) {
            return false;
        }
        Object helper = menuHelper != null ? menuHelper : activeMenuRef.get();
        if (helper == null) {
            return false;
        }
        try {
            Object media = InstagramMedia.storyMedia(helper);
            return saveStoryMedia(media);
        } catch (Throwable failure) {
            Logger.printException(() -> "StoryDownload: failed saving story", failure);
            return false;
        }
    }

    static boolean saveStoryMedia(@Nullable Object media) {
        if (media == null) {
            return false;
        }
        boolean preferPhoto = InstagramMedia.isPhotoStoryWithMusic(media);
        if (preferPhoto) {
            String imageUrl = InstagramMedia.bestImageUrl(media);
            if (imageUrl != null) {
                MediaDownloader.download(
                        null,
                        imageUrl,
                        MediaDownloader.MediaKind.IMAGE,
                        InstagramMedia.buildFileName("story", media, "jpg")
                );
                return true;
            }
        }
        String videoUrl = InstagramMedia.bestVideoUrl(media);
        if (videoUrl != null) {
            MediaDownloader.download(
                    null,
                    videoUrl,
                    MediaDownloader.MediaKind.VIDEO,
                    InstagramMedia.buildFileName("story", media, "mp4")
            );
            return true;
        }
        String imageUrl = InstagramMedia.bestImageUrl(media);
        if (imageUrl != null) {
            MediaDownloader.download(
                    null,
                    imageUrl,
                    MediaDownloader.MediaKind.IMAGE,
                    InstagramMedia.buildFileName("story", media, "jpg")
            );
            return true;
        }
        return false;
    }

    /** Invokes the menu's dismiss listener when our Download choice handles the tap. */
    public static void menuClosed(@Nullable Object dismissListener) {
        if (dismissListener instanceof DialogInterface.OnDismissListener) {
            try {
                ((DialogInterface.OnDismissListener) dismissListener).onDismiss(null);
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean containsDownload(@NonNull CharSequence[] items) {
        for (CharSequence existing : items) {
            if (existing != null && DOWNLOAD_LABEL.contentEquals(existing)) {
                return true;
            }
        }
        return false;
    }
}
