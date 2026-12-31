package app.morphe.extension.shared.patches.components;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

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
}
