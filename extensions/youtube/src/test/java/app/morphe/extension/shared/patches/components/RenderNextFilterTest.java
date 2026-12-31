package app.morphe.extension.shared.patches.components;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import app.morphe.extension.shared.StringTrieSearch;
import app.morphe.extension.shared.patches.ElementProtoParserPatch;
import app.morphe.extension.shared.patches.components.LithoFilterPatch.LithoFilterParameters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class RenderNextFilterTest {

    private static final byte[] STYLE_SHEET =
            new byte[]{(byte) 0xEA, (byte) 0x81, (byte) 0xD5, (byte) 0xB8, 0x0E};
    private static final byte[] CLASS_PROPERTIES =
            new byte[]{(byte) 0xEA, (byte) 0xEB, (byte) 0xD2, (byte) 0xFF, 0x0E};

    private static byte[] protoString(String value) {
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(utf8.length + 2);
        out.write(0x0A); // protobuf string tag
        out.write(utf8.length);
        out.write(utf8, 0, utf8.length);
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... arrays) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] array : arrays) {
            out.write(array, 0, array.length);
        }
        return out.toByteArray();
    }

    @Test
    public void checkedElementKeepsItsBytesAndCanBeHidden() {
        byte[] original = new byte[]{1, 2, 3};
        byte[] hooked = new byte[]{4, 5};

        ElementProtoParserPatch.onRenderNextCheck();
        assertNull(ElementProtoParserPatch.getHookedElement(original));
        ElementProtoParserPatch.setHookedElement(original, hooked);
        assertSame(hooked, ElementProtoParserPatch.getHookedElement(original));

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(original, hooked);
        assertTrue(ElementProtoParserPatch.hideCheckedElement(hooked));
        byte[] hidden = ElementProtoParserPatch.getHookedElement(original);
        assertNotNull(hidden);
        assertEquals(0, hidden.length);
        // Consumed once.
        assertNull(ElementProtoParserPatch.getHookedElement(original));
    }

    @Test
    public void hideCheckedElementIgnoresDifferentElement() {
        byte[] original = new byte[]{1, 2, 3};
        byte[] hooked = new byte[]{4, 5};

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(original, hooked);
        assertFalse(ElementProtoParserPatch.hideCheckedElement(new byte[]{4, 5}));
        assertSame(hooked, ElementProtoParserPatch.getHookedElement(original));
        assertFalse(ElementProtoParserPatch.hideCheckedElement(hooked));
    }

    @Test
    public void extractsTemplateIdentifiersIncludingLengthCollisions() {
        assertEquals(
                "shorts_shelf_carousel.eml-js",
                RenderNextFilterPatch.findElementIdentifier(protoString("shorts_shelf_carousel.eml-js|e9138002c0b28eb4"))
        );
        assertEquals(
                "shorts_video_cell.e-w",
                RenderNextFilterPatch.findElementIdentifier(protoString("shorts_video_cell.e-w|a8d3a40ddfa892c1"))
        );
        assertEquals(
                "shorts_shelf_carousel.e",
                RenderNextFilterPatch.findElementIdentifier(protoString("shorts_shelf_carousel.e|123456"))
        );

        // Length 52 is ASCII '4', which is itself a valid identifier character.
        String fiftyTwoCharTemplate = "video_lockup_with_attachment.eml-fe|e9138002c0b28eb4";
        assertEquals(52, fiftyTwoCharTemplate.length());
        assertEquals(
                "video_lockup_with_attachment.eml-fe",
                RenderNextFilterPatch.findElementIdentifier(protoString(fiftyTwoCharTemplate))
        );

        // 2-byte protobuf varint length (130 = 0x82 0x01) must not strip the leading identifier character.
        StringBuilder longTemplate = new StringBuilder("shorts_lockup_cell.eml-js|");
        while (longTemplate.length() < 130) {
            longTemplate.append('a');
        }
        byte[] longBytes = concat(
                new byte[]{0x0A, (byte) 0x82, 0x01},
                longTemplate.toString().getBytes(StandardCharsets.US_ASCII)
        );
        assertEquals("shorts_lockup_cell.eml-js", RenderNextFilterPatch.findElementIdentifier(longBytes));

        // Ordinary non-template text returns null.
        assertNull(RenderNextFilterPatch.findElementIdentifier(protoString("regular_file.exe|1234")));
    }

    @Test
    public void singleByteLengthPrecededByHighBitAndTagDoesNotTriggerTwoByteVarintHeuristic() {
        // QA #1 regression: [0x85, 0x0A, 0x34] + 52-byte horizontal_shelf_slots template.
        String shelfTemplate = "horizontal_shelf_slots.eml-js|0123456789abcdef012345";
        assertEquals(52, shelfTemplate.length());
        byte[] shelfBytes = concat(
                new byte[]{(byte) 0x85, 0x0A, 0x34},
                shelfTemplate.getBytes(StandardCharsets.US_ASCII)
        );
        assertEquals(
                "horizontal_shelf_slots.eml-js",
                RenderNextFilterPatch.findElementIdentifier(shelfBytes)
        );

        // QA #1 regression: [0x80, 0x0A, 0x34] + 52-byte video_lockup_with_attachment template.
        String lockupTemplate = "video_lockup_with_attachment.eml-fe|e9138002c0b28eb4";
        assertEquals(52, lockupTemplate.length());
        byte[] lockupBytes = concat(
                new byte[]{(byte) 0x80, 0x0A, 0x34},
                lockupTemplate.getBytes(StandardCharsets.US_ASCII)
        );
        assertEquals(
                "video_lockup_with_attachment.eml-fe",
                RenderNextFilterPatch.findElementIdentifier(lockupBytes)
        );
    }

    @Test
    public void handlesNullEmptyAndLinearTimeRepeatedTemplatePrefixRuns() {
        assertNull(RenderNextFilterPatch.findElementIdentifier(null));
        assertNull(RenderNextFilterPatch.findElementIdentifier(new byte[0]));

        // Security #2 regression: 100 KB of repeated ".e-" with no '|' must run in O(N), not O(N^2).
        int repeatCount = 34_000;
        byte[] repeated = new byte[repeatCount * 3];
        for (int i = 0; i < repeatCount; i++) {
            repeated[i * 3] = '.';
            repeated[i * 3 + 1] = 'e';
            repeated[i * 3 + 2] = '-';
        }
        long startNanos = System.nanoTime();
        assertNull(RenderNextFilterPatch.findElementIdentifier(repeated));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        assertTrue("Expected linear-time scan (< 1000ms), took " + elapsedMillis + "ms", elapsedMillis < 1000);

        // A valid template after a non-identifier separator following a long ".e-" run is still found.
        byte[] withTrailingTemplate = concat(repeated, protoString("shorts_shelf.e-w|abc123"));
        assertEquals("shorts_shelf.e-w", RenderNextFilterPatch.findElementIdentifier(withTrailingTemplate));
    }

    @Test
    public void concurrentThreadsCannotClobberHiddenCssElement() throws Exception {
        byte[] rawA = new byte[]{10, 20, 30};
        byte[] cssA = concat(
                protoString("shorts_shelf_carousel.eml-js|threadA"),
                STYLE_SHEET,
                CLASS_PROPERTIES
        );
        byte[] rawB = new byte[]{40, 50, 60};
        byte[] hookedB = protoString("lockup.e-w|threadB");

        CountDownLatch threadAHid = new CountDownLatch(1);
        CountDownLatch threadBFinished = new CountDownLatch(1);
        AtomicReference<Throwable> threadBError = new AtomicReference<>();

        Thread threadB = new Thread(() -> {
            try {
                assertTrue(threadAHid.await(5, TimeUnit.SECONDS));
                // Concurrent check/set/get and a second onRenderNextCheck on Thread B must not touch Thread A.
                ElementProtoParserPatch.onRenderNextCheck();
                ElementProtoParserPatch.setHookedElement(rawB, hookedB);
                assertSame(hookedB, ElementProtoParserPatch.getHookedElement(rawB));
                ElementProtoParserPatch.onRenderNextCheck();
            } catch (Throwable t) {
                threadBError.set(t);
            } finally {
                threadBFinished.countDown();
            }
        });
        threadB.start();

        // Thread A caches cssA, hides it via hideCheckedElement, then pauses while Thread B runs.
        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(rawA, cssA);
        assertTrue(ElementProtoParserPatch.hideCheckedElement(cssA));
        threadAHid.countDown();

        assertTrue(threadBFinished.await(5, TimeUnit.SECONDS));
        threadB.join(5000);
        assertNull("Thread B threw: " + threadBError.get(), threadBError.get());

        // Thread A must still receive the emptied byte[0] so Litho never renders cssA.
        byte[] resultA = ElementProtoParserPatch.getHookedElement(rawA);
        assertNotNull(resultA);
        assertEquals(0, resultA.length);
        assertNull(ElementProtoParserPatch.getHookedElement(rawA));
    }

    @Test
    public void detectsCssStyledElementsOnlyWhenBothExtensionsPresent() {
        byte[] plain = protoString("shorts_shelf_carousel.eml-js|abc");
        byte[] onlySheet = concat(plain, STYLE_SHEET);
        byte[] onlyClass = concat(plain, CLASS_PROPERTIES);
        byte[] cssStyled = concat(plain, STYLE_SHEET, CLASS_PROPERTIES);

        assertFalse(RenderNextFilterPatch.isStyledWithCss(plain));
        assertFalse(RenderNextFilterPatch.isStyledWithCss(onlySheet));
        assertFalse(RenderNextFilterPatch.isStyledWithCss(onlyClass));
        assertTrue(RenderNextFilterPatch.isStyledWithCss(cssStyled));
    }

    @Test
    public void nonCssShortsElementFallsBackToLitho() {
        byte[] element = protoString("shorts_shelf_carousel.eml-js|abc123");
        StringTrieSearch identifiers = new StringTrieSearch();
        identifiers.addPattern("shorts_shelf", (text, start, len, param) -> true);
        StringTrieSearch paths = new StringTrieSearch();

        byte[] result = RenderNextFilterPatch.filterElement(element, identifiers, paths, false);
        assertEquals(0, result.length);
    }

    @Test
    public void cssStyledShortsElementIsHiddenViaProtoParserWhenContextNotUnknown() {
        byte[] raw = new byte[]{9, 9, 9};
        byte[] cssShorts = concat(
                protoString("shorts_shelf_carousel.eml-js|abc123"),
                STYLE_SHEET,
                CLASS_PROPERTIES
        );
        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(raw, cssShorts);

        StringTrieSearch identifiers = new StringTrieSearch();
        identifiers.addPattern("shorts_shelf", (text, start, len, param) -> true);
        StringTrieSearch paths = new StringTrieSearch();

        byte[] result = RenderNextFilterPatch.filterElement(cssShorts, identifiers, paths, false);
        assertEquals(0, result.length);
        byte[] hooked = ElementProtoParserPatch.getHookedElement(raw);
        assertNotNull(hooked);
        assertEquals(0, hooked.length);
    }

    @Test
    public void cssStyledElementReadingUnknownContextIsNotForcedToLitho() {
        byte[] raw = new byte[]{7, 7, 7};
        byte[] cssLockup = concat(
                protoString("lockup.e-w|abc123"),
                STYLE_SHEET,
                CLASS_PROPERTIES
        );
        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(raw, cssLockup);

        StringTrieSearch identifiers = new StringTrieSearch();
        StringTrieSearch paths = new StringTrieSearch();
        paths.addPattern("lockup.e", (text, start, len, param) -> {
            LithoFilterParameters p = (LithoFilterParameters) param;
            // Reading Litho-only context marks unknownValueRead = true.
            return p.contextInterface.isHomeFeedOrRelatedVideo();
        });

        byte[] result = RenderNextFilterPatch.filterElement(cssLockup, identifiers, paths, false);
        assertSame(cssLockup, result);
        assertSame(cssLockup, ElementProtoParserPatch.getHookedElement(raw));
    }

    @Test
    public void priorNonMatchingCallbackDoesNotPoisonUnknownValueRead() {
        byte[] raw = new byte[]{8, 8, 8};
        byte[] cssShorts = concat(
                protoString("shorts_shelf_carousel.eml-js|abc123"),
                STYLE_SHEET,
                CLASS_PROPERTIES
        );
        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(raw, cssShorts);

        StringTrieSearch identifiers = new StringTrieSearch();
        // First callback probes Litho-only context and returns false.
        identifiers.addPattern("shorts", (text, start, len, param) -> {
            LithoFilterParameters p = (LithoFilterParameters) param;
            RenderNextFilterPatch.resetUnknownValueRead(p.contextInterface);
            p.contextInterface.isHomeFeedOrRelatedVideo();
            return false;
        });
        // Second callback resets unknownValueRead (matching LithoFilterPatch.filterUsingCallbacks) and hides cleanly.
        identifiers.addPattern("shorts_shelf", (text, start, len, param) -> {
            LithoFilterParameters p = (LithoFilterParameters) param;
            RenderNextFilterPatch.resetUnknownValueRead(p.contextInterface);
            return true;
        });

        byte[] result = RenderNextFilterPatch.filterElement(cssShorts, identifiers, new StringTrieSearch(), false);
        assertEquals(0, result.length);
        byte[] hooked = ElementProtoParserPatch.getHookedElement(raw);
        assertNotNull(hooked);
        assertEquals(0, hooked.length);
    }

    @Test
    public void bufferBytesAreExposedToFiltersAndRegularVideosPassThrough() {
        byte[] shortLockup = concat(
                protoString("lockup.e-w|short1"),
                protoString("https://i.ytimg.com/vi_webp/abcdefghijk/oardefault.webp")
        );
        byte[] regularLockup = concat(
                protoString("lockup.e-w|video1"),
                protoString("https://i.ytimg.com/vi_webp/abcdefghijk/hq720.webp")
        );

        StringTrieSearch paths = new StringTrieSearch();
        paths.addPattern("lockup.e", (text, start, len, param) -> {
            LithoFilterParameters p = (LithoFilterParameters) param;
            String bufferText = new String(p.buffer(), StandardCharsets.ISO_8859_1);
            return bufferText.contains("/oardefault.webp");
        });

        assertEquals(0, RenderNextFilterPatch.filterElement(shortLockup, new StringTrieSearch(), paths, false).length);
        assertSame(regularLockup, RenderNextFilterPatch.filterElement(regularLockup, new StringTrieSearch(), paths, false));
    }

    @Test
    public void getHookedElementMatchesCopiedBytesAndRejectsMismatch() {
        byte[] original = new byte[]{1, 2, 3, 4};
        byte[] hooked = new byte[]{9, 8};

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(original, hooked);
        assertSame(hooked, ElementProtoParserPatch.getHookedElement(new byte[]{1, 2, 3, 4}));
        assertNull(ElementProtoParserPatch.getHookedElement(new byte[]{1, 2, 3, 4}));

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(original, hooked);
        assertNull(ElementProtoParserPatch.getHookedElement(new byte[]{1, 2, 3, 5}));
        assertNull(ElementProtoParserPatch.getHookedElement(original));

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(original, hooked);
        assertNull(ElementProtoParserPatch.getHookedElement(new byte[]{1, 2, 3}));
        assertNull(ElementProtoParserPatch.getHookedElement(original));

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(original, hooked);
        assertNull(ElementProtoParserPatch.getHookedElement(null));
        assertNull(ElementProtoParserPatch.getHookedElement(original));
    }

    @Test
    public void identifiesRenderNextContextOnly() {
        ContextInterface renderNextContext = RenderNextFilterPatch.getElementContext(
                protoString("shorts_shelf.e-w|abc")
        );
        assertNotNull(renderNextContext);
        assertTrue(RenderNextFilterPatch.isRenderNextContext(renderNextContext));
        assertFalse(RenderNextFilterPatch.isRenderNextContext(null));

        ContextInterface lithoContext = new ContextInterface() {
            @Override
            public String patch_getIdentifier() {
                return "shorts_shelf.e-w";
            }

            @Override
            public StringBuilder patch_getPathBuilder() {
                return new StringBuilder("shorts_shelf.e-w|");
            }

            @Override
            public Integer patch_getHeightConstraint() {
                return null;
            }

            @Override
            public Object patch_getHorizontalCollectionSwipeProtector() {
                return null;
            }
        };
        assertFalse(RenderNextFilterPatch.isRenderNextContext(lithoContext));
    }

    @Test
    public void cssStyledRenderNextShortsHideWithoutReadingSwipeProtector() {
        byte[] raw = new byte[]{5, 6, 7};
        byte[] cssShelf = concat(
                protoString("horizontal_shelf_slots.eml-js|https://i.ytimg.com/vi_webp/abc/oardefault.webp"),
                STYLE_SHEET,
                CLASS_PROPERTIES
        );
        byte[] cssMixedShelf = concat(
                protoString("horizontal_shelf_slots.eml-js|/oardefault.webp|/mqdefault.webp"),
                STYLE_SHEET,
                CLASS_PROPERTIES
        );
        byte[] cssShortsHeader = concat(
                protoString("shelf_header.eml-js|youtube_shorts"),
                STYLE_SHEET,
                CLASS_PROPERTIES
        );
        byte[] cssRegularHeader = concat(
                protoString("shelf_header.eml-js|Breaking news"),
                STYLE_SHEET,
                CLASS_PROPERTIES
        );
        boolean[] regularHeaderCallbackRan = new boolean[1];
        boolean[] regularHeaderUnknownRead = new boolean[1];
        boolean[] shortsHeaderUnknownRead = new boolean[1];

        StringTrieSearch identifiers = new StringTrieSearch();
        identifiers.addPattern("horizontal_shelf_slots.e", (text, start, len, param) -> {
            LithoFilterParameters p = (LithoFilterParameters) param;
            String s = new String(p.buffer(), StandardCharsets.ISO_8859_1);
            boolean shortsOnly = s.contains("/oardefault.webp") && !s.contains("/mqdefault.webp");
            if (!shortsOnly) return false;
            return RenderNextFilterPatch.isRenderNextContext(p.contextInterface)
                    || p.contextInterface.isHomeFeedOrRelatedVideo();
        });
        identifiers.addPattern("shelf_header.e", (text, start, len, param) -> {
            LithoFilterParameters p = (LithoFilterParameters) param;
            String s = new String(p.buffer(), StandardCharsets.ISO_8859_1);
            if (RenderNextFilterPatch.isRenderNextContext(p.contextInterface)) {
                boolean shortsHeader = s.contains("youtube_shorts");
                if (shortsHeader) {
                    shortsHeaderUnknownRead[0] = RenderNextFilterPatch.isUnknownValueRead(p.contextInterface);
                } else {
                    regularHeaderCallbackRan[0] = true;
                    regularHeaderUnknownRead[0] = RenderNextFilterPatch.isUnknownValueRead(p.contextInterface);
                }
                return shortsHeader;
            }
            return false;
        });

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(raw, cssShelf);
        assertEquals(0, RenderNextFilterPatch.filterElement(cssShelf, identifiers, new StringTrieSearch(), false).length);
        assertEquals(0, ElementProtoParserPatch.getHookedElement(raw).length);

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(raw, cssMixedShelf);
        assertSame(cssMixedShelf, RenderNextFilterPatch.filterElement(cssMixedShelf, identifiers, new StringTrieSearch(), false));
        assertSame(cssMixedShelf, ElementProtoParserPatch.getHookedElement(raw));

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(raw, cssShortsHeader);
        assertEquals(0, RenderNextFilterPatch.filterElement(cssShortsHeader, identifiers, new StringTrieSearch(), false).length);
        assertEquals(0, ElementProtoParserPatch.getHookedElement(raw).length);
        assertFalse(shortsHeaderUnknownRead[0]);

        ElementProtoParserPatch.onRenderNextCheck();
        ElementProtoParserPatch.setHookedElement(raw, cssRegularHeader);
        assertSame(cssRegularHeader, RenderNextFilterPatch.filterElement(cssRegularHeader, identifiers, new StringTrieSearch(), false));
        assertSame(cssRegularHeader, ElementProtoParserPatch.getHookedElement(raw));
        assertTrue(regularHeaderCallbackRan[0]);
        assertFalse(regularHeaderUnknownRead[0]);
    }
}
