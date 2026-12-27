package app.morphe.extension.instagram.download;

import android.content.Context;

import androidx.annotation.Nullable;

import app.morphe.extension.instagram.InstagramHooks;
import app.morphe.extension.shared.Logger;

/**
 * Runtime hooks and patch-populated bridges for the "Download voice messages" patch.
 */
@SuppressWarnings({"unused", "SameReturnValue"})
public final class VoiceMessage {
    private VoiceMessage() {
    }

    /** Patch-populated bridge returning the remote audio URL of a DM voice message, or null. */
    @Nullable
    public static String audio(@Nullable Object message) {
        return null;
    }

    /** Patch-populated bridge returning the voice media view mode string, or null. */
    @Nullable
    public static String viewMode(@Nullable Object message) {
        return null;
    }

    /** Offers Save on DM voice messages carrying a playable remote audio URL. */
    public static boolean offer(int originalAllowed, @Nullable Object message) {
        if (originalAllowed != 0) {
            return true;
        }
        if (!InstagramHooks.downloadVoiceMessages() || message == null) {
            return false;
        }
        try {
            return InstagramMedia.isHttpUrl(audio(message));
        } catch (Throwable failure) {
            return false;
        }
    }

    /** Saves a DM voice message as an audio file when enabled and an HTTP(S) URL is available. */
    public static boolean save(@Nullable Context context, @Nullable Object message) {
        if (!InstagramHooks.downloadVoiceMessages() || message == null) {
            return false;
        }
        try {
            String url = audio(message);
            if (!InstagramMedia.isHttpUrl(url)) {
                return false;
            }
            String mode = viewMode(message);
            String prefix = (mode != null && !mode.trim().isEmpty())
                    ? "ig_voice_" + InstagramMedia.sanitizeToken(mode, "clip")
                    : "ig_voice";
            String fileName = prefix + "_" + System.currentTimeMillis() + ".m4a";
            MediaDownloader.download(context, url, MediaDownloader.MediaKind.AUDIO, fileName);
            return true;
        } catch (Throwable failure) {
            Logger.printException(() -> "VoiceMessage: failed saving DM voice message", failure);
            return false;
        }
    }
}
