package app.morphe.extension.instagram.reels;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Field;

import app.morphe.extension.instagram.InstagramExtensionTest;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

public class ReelCleanupTest {

    @BeforeClass
    public static void ensureContext() {
        InstagramExtensionTest.initFakeContext();
    }

    @Before
    public void resetSettings() {
        Settings.REELS_HIDE_FOLLOW_BUTTON.save(true);
        Settings.REELS_HIDE_PROMO_PILLS.save(true);
        Settings.REELS_HIDE_CAMERA_BUTTON.save(true);
        Settings.REELS_HIDE_SOCIAL_OVERLAYS.save(true);
    }

    @Test
    public void hooksAreSafeBeforeContextIsSet() throws Exception {
        Field contextField = Utils.class.getDeclaredField("context");
        contextField.setAccessible(true);
        Object previous = contextField.get(null);
        try {
            contextField.set(null, null);
            assertFalse(Utils.isContextSet());

            assertTrue(ReelCleanup.hideFollowButton());
            assertTrue(ReelCleanup.hidePromoPills());
            assertTrue(ReelCleanup.hideCameraButton());
            assertTrue(ReelCleanup.hideSocialOverlays());
        } finally {
            contextField.set(null, previous);
        }
    }

    @Test
    public void cleanupTogglesDefaultOnAndRespondToSettingChanges() {
        assertTrue(ReelCleanup.hideFollowButton());
        assertTrue(ReelCleanup.hidePromoPills());
        assertTrue(ReelCleanup.hideCameraButton());
        assertTrue(ReelCleanup.hideSocialOverlays());

        assertTrue(Settings.REELS_HIDE_FOLLOW_BUTTON.save(false));
        assertFalse(ReelCleanup.hideFollowButton());
        assertTrue(ReelCleanup.hidePromoPills());

        assertTrue(Settings.REELS_HIDE_PROMO_PILLS.save(false));
        assertFalse(ReelCleanup.hidePromoPills());

        assertTrue(Settings.REELS_HIDE_CAMERA_BUTTON.save(false));
        assertFalse(ReelCleanup.hideCameraButton());

        assertTrue(Settings.REELS_HIDE_SOCIAL_OVERLAYS.save(false));
        assertFalse(ReelCleanup.hideSocialOverlays());
    }
}
