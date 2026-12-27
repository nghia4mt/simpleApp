package app.morphe.extension.instagram.download;

import android.content.Context;

import androidx.annotation.Nullable;

/**
 * Coordinates DM long-press Save menu offers and saves across direct-message media handlers.
 */
@SuppressWarnings("unused")
public final class DirectSaveMenu {
    private DirectSaveMenu() {
    }

    /** Returns true (as int 1) when a direct message should show the Save action. */
    public static boolean offer(int originalAllowed, @Nullable Object message) {
        if (originalAllowed != 0) {
            return true;
        }
        return VoiceMessage.offer(originalAllowed, message);
    }

    /** Intercepts a direct message Save action when handled by our custom downloader. */
    public static boolean save(@Nullable Context context, @Nullable Object message) {
        return VoiceMessage.save(context, message);
    }
}
