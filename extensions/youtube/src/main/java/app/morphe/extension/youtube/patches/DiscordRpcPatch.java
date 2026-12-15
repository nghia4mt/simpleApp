/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/6142
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.youtube.patches;

import android.media.MediaMetadata;

import androidx.annotation.Nullable;

/**
 * Shows the playing video with Discord RPC (no-op in minimal bundle).
 */
@SuppressWarnings("unused")
public final class DiscordRpcPatch {

    private DiscordRpcPatch() {
    }

    /**
     * Injection point.
     */
    public static void onSetMetadata(@Nullable MediaMetadata metadata) {
    }

    /**
     * Re-evaluates the presence after Ghost mode changed, to hide or resume it immediately.
     */
    public static void onGhostModeChanged() {
    }
}
