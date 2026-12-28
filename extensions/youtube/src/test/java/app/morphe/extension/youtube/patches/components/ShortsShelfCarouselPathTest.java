package app.morphe.extension.youtube.patches.components;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ShortsShelfCarouselPathTest {

    @Test
    public void identifiesShortsShelfCarouselRoot() {
        assertTrue(ShortsShelfCarouselPath.isRoot("shorts_shelf_carousel.e"));
    }

    @Test
    public void doesNotFilterNestedShortsLockupCellsSeparately() {
        assertFalse(ShortsShelfCarouselPath.isRoot(
                "shorts_shelf_carousel.e|shorts_lockup_cell.e"
        ));
    }

    @Test
    public void preservesOrdinaryVideoLockups() {
        assertFalse(ShortsShelfCarouselPath.isRoot("lockup.e"));
    }
}
