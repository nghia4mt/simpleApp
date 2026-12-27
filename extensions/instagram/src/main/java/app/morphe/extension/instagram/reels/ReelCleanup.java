package app.morphe.extension.instagram.reels;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

/**
 * Lightweight, BaseSettings-free hook entry points for the "Clean up Reels" patch.
 * <p>
 * Each hook fails open (returns {@code false} if reading settings throws) and defaults
 * to {@code true} before {@link Utils#setContext} completes, matching the patch default.
 */
@SuppressWarnings("unused")
public final class ReelCleanup {
    private ReelCleanup() {
    }

    /** Returns true when the Follow / Subscribe buttons beside a reel author should be hidden. */
    public static boolean hideFollowButton() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.REELS_HIDE_FOLLOW_BUTTON.get();
        } catch (Throwable failure) {
            return false;
        }
    }

    /** Returns true when Meta AI, template, attribution, shop, and poll promo pills should be hidden. */
    public static boolean hidePromoPills() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.REELS_HIDE_PROMO_PILLS.get();
        } catch (Throwable failure) {
            return false;
        }
    }

    /** Returns true when the Create (+) camera button on standalone Reel viewer top bars should be hidden. */
    public static boolean hideCameraButton() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.REELS_HIDE_CAMERA_BUTTON.get();
        } catch (Throwable failure) {
            return false;
        }
    }

    /** Returns true when friendly viewer and inline comment social overlays on Reels should be hidden. */
    public static boolean hideSocialOverlays() {
        if (!Utils.isContextSet()) {
            return true;
        }
        try {
            return Settings.REELS_HIDE_SOCIAL_OVERLAYS.get();
        } catch (Throwable failure) {
            return false;
        }
    }
}
