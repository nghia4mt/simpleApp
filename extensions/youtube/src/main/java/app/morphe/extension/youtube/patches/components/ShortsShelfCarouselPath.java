/*
 * Copyright 2026 Morphe.
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.patches.components;

final class ShortsShelfCarouselPath {
    static final String PATH = "shorts_shelf_carousel.e";

    private ShortsShelfCarouselPath() {
    }

    static boolean isRoot(CharSequence path) {
        String pathString = path.toString();
        int carouselIndex = pathString.indexOf(PATH);
        return carouselIndex >= 0
                && pathString.indexOf(".e", carouselIndex + PATH.length()) < 0;
    }
}
