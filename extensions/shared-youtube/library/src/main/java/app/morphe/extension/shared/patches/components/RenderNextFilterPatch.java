/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches/pull/6375
 * https://github.com/MorpheApp/morphe-patches/pull/6842
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.extension.shared.patches.components;

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.StringTrieSearch;
import app.morphe.extension.shared.patches.ElementProtoParserPatch;
import app.morphe.extension.shared.patches.components.LithoFilterPatch.LithoFilterParameters;
import app.morphe.extension.shared.patches.components.LithoFilterPatch.LithoLogging;
import app.morphe.extension.shared.settings.SharedYouTubeSettings;

/**
 * Applies the filters of {@link LithoFilterPatch} to elements that RenderNext draws.
 */
@SuppressWarnings("unused")
public final class RenderNextFilterPatch {

    /**
     * Start of the extension of template names, which is ".eml", or ".e" in newer A/B tests.
     */
    private static final byte[] TEMPLATE_EXTENSION = ".e".getBytes(StandardCharsets.US_ASCII);

    /**
     * Protobuf key of the StyleSheet extension (484616221) of the element properties,
     * the stylesheet the CSS classes of the element are resolved with.
     */
    private static final byte[] STYLE_SHEET =
            new byte[]{(byte) 0xEA, (byte) 0x81, (byte) 0xD5, (byte) 0xB8, 0x0E};

    /**
     * Protobuf key of the ClassProperties extension (503223997) of the element properties,
     * the CSS classes of the element.
     */
    private static final byte[] CLASS_PROPERTIES =
            new byte[]{(byte) 0xEA, (byte) 0xEB, (byte) 0xD2, (byte) 0xFF, 0x0E};

    /**
     * Context passed to Litho filters when evaluating a RenderNext element from its raw bytes.
     * Tracks whether a filter read a Litho-only context value that RenderNext does not expose.
     */
    static final class RenderNextContext implements ContextInterface {
        private final String identifier;
        private final StringBuilder pathBuilder;
        private boolean unknownValueRead;

        RenderNextContext(String identifier) {
            this.identifier = identifier;
            this.pathBuilder = new StringBuilder(identifier.length() + 1)
                    .append(identifier)
                    .append('|');
        }

        @Override
        public String patch_getIdentifier() {
            return identifier;
        }

        @Override
        public StringBuilder patch_getPathBuilder() {
            return pathBuilder;
        }

        @Nullable
        @Override
        public Integer patch_getHeightConstraint() {
            unknownValueRead = true;
            return null;
        }

        @Nullable
        @Override
        public Object patch_getHorizontalCollectionSwipeProtector() {
            unknownValueRead = true;
            return null;
        }

        void resetUnknownValueRead() {
            unknownValueRead = false;
        }

        boolean isUnknownValueRead() {
            return unknownValueRead;
        }
    }

    private RenderNextFilterPatch() {
    }

    static void resetUnknownValueRead(@Nullable ContextInterface context) {
        if (context instanceof RenderNextContext renderNextContext) {
            renderNextContext.resetUnknownValueRead();
        }
    }

    /**
     * @return If the context represents a RenderNext element evaluated from raw bytes.
     */
    public static boolean isRenderNextContext(@Nullable ContextInterface context) {
        return context instanceof RenderNextContext;
    }

    /**
     * @return If a value that RenderNext does not provide was read from the context, such as
     *         the swipe protector that distinguishes channel collections from the Home feed.
     */
    public static boolean isUnknownValueRead(@Nullable ContextInterface context) {
        return context instanceof RenderNextContext renderNextContext && renderNextContext.isUnknownValueRead();
    }

    /**
     * @return A context for a RenderNext element with the root template identifier as both
     *         identifier and root path ({@code identifier|}), or null if no identifier is found.
     */
    @Nullable
    public static ContextInterface getElementContext(@Nullable byte[] element) {
        if (element == null || element.length == 0) {
            return null;
        }
        String identifier = findElementIdentifier(element);
        return identifier == null ? null : new RenderNextContext(identifier);
    }

    /**
     * @return If the element is styled with CSS. Litho cannot resolve these styles and crashes if
     *         forced to render them, so filtered CSS elements are hidden via
     *         {@link ElementProtoParserPatch#hideCheckedElement(byte[])} instead.
     */
    public static boolean isStyledWithCss(@Nullable byte[] element) {
        return element != null
                && indexOfBytes(element, STYLE_SHEET, 0) >= 0
                && indexOfBytes(element, CLASS_PROPERTIES, 0) >= 0;
    }

    /**
     * Injection point.
     * Called when the app checks if RenderNext draws an element of a list, such as the feed, instead of Litho.
     * <p>
     * Litho filters do not see elements drawn by RenderNext because RenderNext keeps element trees in native code.
     * Filtered non-CSS elements return empty bytes so the check falls back to Litho, where the filter hides them
     * and removes the list item. Filtered CSS-styled elements that do not depend on Litho-only context fields are
     * hidden via {@link ElementProtoParserPatch#hideCheckedElement(byte[])} so the item is removed without Litho
     * attempting to resolve CSS.
     *
     * @param element The bytes of the element checked for RenderNext enablement.
     * @return The original element bytes, or empty bytes to bypass RenderNext.
     */
    @Nullable
    public static byte[] getRenderNextElement(@Nullable byte[] element) {
        if (element == null || element.length == 0) {
            return element;
        }
        try {
            return filterElement(
                    element,
                    LithoFilterPatch.identifierSearchTree,
                    LithoFilterPatch.pathSearchTree,
                    SharedYouTubeSettings.DEBUG_LITHO.get() != LithoLogging.DISABLED
            );
        } catch (Exception ex) {
            Logger.printException(() -> "getRenderNextElement failure", ex);
            return element;
        }
    }

    static byte[] filterElement(byte[] element,
                                StringTrieSearch identifierSearchTree,
                                StringTrieSearch pathSearchTree,
                                boolean logDebug) {
        ContextInterface context = getElementContext(element);
        if (context == null) {
            return element;
        }

        String identifier = context.patch_getIdentifier();
        StringBuilder pathBuilder = context.patch_getPathBuilder();
        LithoFilterParameters parameter = new LithoFilterParameters(
                context, identifier, pathBuilder, null, null, element);
        if (logDebug) {
            Logger.printDebug(() -> "Searching RenderNext element " + parameter);
        }

        if (identifierSearchTree.matches(identifier, parameter)
                || pathSearchTree.matches(pathBuilder, parameter)) {
            if (isStyledWithCss(element)) {
                if (isUnknownValueRead(context)
                        || !ElementProtoParserPatch.hideCheckedElement(element)) {
                    if (logDebug) {
                        Logger.printDebug(() -> "Not hiding element styled with CSS: " + identifier);
                    }
                    return element;
                }
                if (logDebug) {
                    Logger.printDebug(() -> "Removing filtered element styled with CSS: " + identifier);
                }
                return LithoFilterPatch.EMPTY_BYTE_ARRAY;
            }

            if (logDebug) {
                Logger.printDebug(() -> "Drawing filtered element with Litho: " + identifier);
            }
            return LithoFilterPatch.EMPTY_BYTE_ARRAY;
        }

        return element;
    }

    private static boolean isIdentifierChar(int c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || c == '_' || c == '-' || c == '.';
    }

    /**
     * @return The identifier of an element, such as {@code shorts_shelf_carousel.eml-js} or
     *         {@code lockup.e-w}, from the first template text ({@code name.eml...|hash} or
     *         {@code name.e...|hash}) in the protobuf bytes, or null if none is found.
     */
    @Nullable
    public static String findElementIdentifier(@Nullable byte[] element) {
        if (element == null || element.length == 0) {
            return null;
        }
        for (int index = indexOfBytes(element, TEMPLATE_EXTENSION, 0); index >= 0;
             index = indexOfBytes(element, TEMPLATE_EXTENSION, index + 1)) {
            int end = index + TEMPLATE_EXTENSION.length;
            if (end + 1 < element.length && element[end] == 'm' && element[end + 1] == 'l') {
                end += 2;
            } else if (end < element.length && element[end] != '-' && element[end] != '|') {
                // Another text, such as a file name.
                continue;
            }
            while (end < element.length && isIdentifierChar(element[end])) {
                end++;
            }
            if (end >= element.length || element[end] != '|') {
                index = end;
                continue;
            }
            // The printable bytes after the separator, which can go on past the end of the text.
            int printableEnd = end + 1;
            while (printableEnd < element.length
                    && element[printableEnd] >= 0x20 && element[printableEnd] < 0x7f) {
                printableEnd++;
            }
            int start = index;
            while (start > 0 && isIdentifierChar(element[start - 1])) {
                start--;
            }
            // If preceded by a valid 2-byte protobuf varint length (>= 128) matching the string bounds,
            // start is already exact and must not be shifted by the 1-byte length heuristic.
            boolean hasTwoByteVarintLength = false;
            if (start >= 2
                    && (element[start - 2] & 0x80) != 0
                    && element[start - 1] > 0
                    && element[start - 1] < 0x20) {
                int twoByteLength = (element[start - 2] & 0x7f) | ((element[start - 1] & 0x7f) << 7);
                int textEnd = start + twoByteLength;
                hasTwoByteVarintLength = textEnd > end && textEnd <= printableEnd;
            }
            if (!hasTwoByteVarintLength) {
                // The byte before a text is its length, which can be a letter or a digit,
                // so the start of the text is the first one whose length ends the text after the separator.
                for (int textStart = start; textStart <= index; textStart++) {
                    if (textStart > 0) {
                        int textEnd = textStart + (element[textStart - 1] & 0xff);
                        if (textEnd > end && textEnd <= printableEnd) {
                            start = textStart;
                            break;
                        }
                    }
                }
            }
            if (start < end) {
                return new String(element, start, end - start, StandardCharsets.US_ASCII);
            }
        }
        return null;
    }

    private static int indexOfBytes(byte[] bytes, byte[] pattern, int from) {
        outer:
        for (int i = from, last = bytes.length - pattern.length; i <= last; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (bytes[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
