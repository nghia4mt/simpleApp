/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/5788
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.patches.captions;

@SuppressWarnings("unused")
public final class CopyTranscriptPatch {

    private CopyTranscriptPatch() {
    }

    @SuppressWarnings("SameReturnValue")
    public static boolean isPatchIncluded() {
        return false;
    }

    public static int addFlyoutButton(Object flyoutPanel, int nextButtonIndex, String videoId) {
        return nextButtonIndex;
    }
}
