/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/5096
 * https://github.com/MorpheApp/morphe-patches/pull/6375
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.shared.patches;

import androidx.annotation.Nullable;

import java.util.Arrays;

/**
 * The element converter parses each element to check if it is rendered with RenderNext,
 * and the converted element then parses the element again. The bytes hooked for the check
 * are used again by the converted element, so the element hooks run once for each element.
 */
@SuppressWarnings("unused")
public final class ElementProtoParserPatch {

    private static final class HookedElement {
        final byte[] bytes;
        final byte[] hookedBytes;

        HookedElement(byte[] bytes, byte[] hookedBytes) {
            this.bytes = bytes;
            this.hookedBytes = hookedBytes;
        }
    }

    /**
     * Whether the current thread is about to parse an element for the RenderNext check.
     */
    private static final ThreadLocal<Boolean> renderNextCheckActive = new ThreadLocal<>();

    /**
     * Element hooked for the RenderNext check on the current thread. Used only by the next element
     * parsed on the same thread, which is the same element parsed by the converted element right after the check.
     */
    private static final ThreadLocal<HookedElement> hookedElement = new ThreadLocal<>();

    /**
     * Injection point. Called before the element is parsed for the RenderNext check.
     */
    public static void onRenderNextCheck() {
        hookedElement.remove();
        renderNextCheckActive.set(Boolean.TRUE);
    }

    /**
     * Injection point. Called before the element hooks.
     *
     * @return The hooked bytes, if the same bytes were hooked for the RenderNext check right before
     *         on this thread, or null to hook the bytes.
     */
    @Nullable
    public static byte[] getHookedElement(@Nullable byte[] bytes) {
        HookedElement element = hookedElement.get();
        if (element == null) {
            return null;
        }
        hookedElement.remove();
        boolean matches = element.bytes == bytes
                || (element.bytes != null && bytes != null
                && element.bytes.length == bytes.length
                && Arrays.equals(element.bytes, bytes));
        return matches ? element.hookedBytes : null;
    }

    /**
     * Removes the bytes of the element that is checked now, so the element hooked again by the converted element
     * is empty, as an element that an element hook hides. Its item is then removed from its list.
     *
     * @param hookedBytes The hooked bytes of the element, which the RenderNext check reads.
     * @return If the element is hidden. Not hidden if it is not checked by the element converter,
     *         such as an element that is not in a list.
     */
    public static boolean hideCheckedElement(byte[] hookedBytes) {
        HookedElement element = hookedElement.get();
        if (element == null || element.hookedBytes != hookedBytes) {
            return false;
        }
        hookedElement.set(new HookedElement(element.bytes, new byte[0]));
        return true;
    }

    /**
     * Injection point. Called after the element hooks.
     */
    public static void setHookedElement(byte[] bytes, byte[] hookedBytes) {
        if (Boolean.TRUE.equals(renderNextCheckActive.get())) {
            renderNextCheckActive.remove();
            hookedElement.set(new HookedElement(bytes, hookedBytes));
        }
    }
}
