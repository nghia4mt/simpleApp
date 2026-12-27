package app.morphe.extension.instagram.reels;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import app.morphe.extension.instagram.InstagramExtensionTest;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

public class ReelsTabTest {

    private enum FakeIgTab {
        FEED,
        SEARCH,
        CREATION,
        CLIPS,
        DIRECT,
        PROFILE
    }

    @BeforeClass
    public static void ensureContext() {
        InstagramExtensionTest.initFakeContext();
    }

    @Before
    public void resetSettings() {
        Settings.HIDE_REELS_TAB.save(true);
    }

    @Test
    public void hooksAreSafeBeforeContextIsSet() throws Exception {
        Field contextField = Utils.class.getDeclaredField("context");
        contextField.setAccessible(true);
        Object previous = contextField.get(null);
        try {
            contextField.set(null, null);
            assertFalse(Utils.isContextSet());

            assertTrue(ReelsTab.shouldHideReelsTab());
            assertEquals(
                    Arrays.asList(FakeIgTab.FEED, FakeIgTab.PROFILE),
                    ReelsTab.filterTabs(Arrays.asList(FakeIgTab.FEED, FakeIgTab.CLIPS, FakeIgTab.PROFILE))
            );
            assertSame(FakeIgTab.FEED, ReelsTab.redirectTab(FakeIgTab.CLIPS));
        } finally {
            contextField.set(null, previous);
        }
    }

    @Test
    public void filterTabsRemovesClipsWithoutMutatingFixedLists() {
        List<Object> fixedTabs = Arrays.asList(
                FakeIgTab.FEED,
                FakeIgTab.SEARCH,
                FakeIgTab.CLIPS,
                FakeIgTab.DIRECT,
                FakeIgTab.PROFILE
        );

        List<Object> filtered = ReelsTab.filterTabs(fixedTabs);
        assertEquals(
                Arrays.asList(FakeIgTab.FEED, FakeIgTab.SEARCH, FakeIgTab.DIRECT, FakeIgTab.PROFILE),
                filtered
        );

        // When disabled, all tabs are kept unchanged.
        assertTrue(Settings.HIDE_REELS_TAB.save(false));
        assertSame(fixedTabs, ReelsTab.filterTabs(fixedTabs));
    }

    @Test
    public void filterTabsHandlesNullEmptyAndClipsOnlySafely() {
        assertNull(ReelsTab.filterTabs(null));
        List<Object> empty = Collections.emptyList();
        assertSame(empty, ReelsTab.filterTabs(empty));

        List<Object> onlyClips = Collections.singletonList(FakeIgTab.CLIPS);
        assertSame(onlyClips, ReelsTab.filterTabs(onlyClips));
    }

    @Test
    public void redirectTabMapsClipsToFeedWhenEnabled() {
        assertNull(ReelsTab.redirectTab(null));
        assertSame(FakeIgTab.FEED, ReelsTab.redirectTab(FakeIgTab.CLIPS));
        assertSame(FakeIgTab.SEARCH, ReelsTab.redirectTab(FakeIgTab.SEARCH));

        assertTrue(Settings.HIDE_REELS_TAB.save(false));
        assertSame(FakeIgTab.CLIPS, ReelsTab.redirectTab(FakeIgTab.CLIPS));
    }
}
