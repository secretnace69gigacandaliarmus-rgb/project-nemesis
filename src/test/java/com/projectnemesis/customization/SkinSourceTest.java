package com.projectnemesis.customization;

import com.projectnemesis.customization.SkinSource.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SkinSourceTest {
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            // typed text | kind | value
            "Notch | PLAYER | Notch",
            "  Notch  | PLAYER | Notch",
            "https://example.com/skin.png | LINK | https://example.com/skin.png",
            "example.com/skin.png | LINK | https://example.com/skin.png",
            "https://example.com/my skin.png | LINK | https://example.com/my%20skin.png",
            "https://imgur.com/AbC1234 | LINK | https://i.imgur.com/AbC1234.png",
            "https://de.namemc.com/skin/0123456789abcdef | LINK | https://s.namemc.com/i/0123456789abcdef.png",
            "https://www.minecraftskins.com/skin/12345/knight/ | LINK | https://www.minecraftskins.com/skin/download/12345",
            "<img src=\"https://example.com/a.png\"> | LINK | https://example.com/a.png",
            "<p><IMG alt='x' SRC='https://example.com/a.png?x=1&amp;y=2'></p> | LINK | https://example.com/a.png?x=1&y=2",
            "<img src=https://example.com/a.png> | LINK | https://example.com/a.png",
            "<a href=\"https://example.com/a.png\">my skin</a> | LINK | https://example.com/a.png",
            "<img src=\"file:knight.png\"> | FILE | knight.png",
            "data:image/png;base64,iVBOR w0KGgo= | EMBEDDED | iVBORw0KGgo=",
            "file:knight.png | FILE | knight.png",
            "file: knight | FILE | knight.png",
            "<b>no picture</b> | INVALID | no_image_in_html",
            "data:text/html;base64,AAAA | INVALID | not_base64",
            "file:../../secret.png | INVALID | bad_file_name",
            "file:C:\\secret.png | INVALID | bad_file_name",
            "what is this | INVALID | unknown_format",
            "ThisNameIsFarTooLong | INVALID | unknown_format",
    })
    void understandsWhatPlayersType(String text, Kind kind, String value) {
        assertEquals(new SkinSource(kind, value), SkinSource.parse(text));
    }

    @Test
    void nothingTypedMeansNoSkin() {
        assertEquals(Kind.NONE, SkinSource.parse(null).kind());
        assertEquals(Kind.NONE, SkinSource.parse("   ").kind());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Notch", "https://example.com/a.png", "data:image/png;base64,iVBORw0KGgo=", "file:knight.png", "", "what is this"})
    void theStoredTextKeepsItsMeaning(String text) {
        SkinSource first = SkinSource.parse(text);
        String stored = first.text();
        assertEquals(stored, SkinSource.parse(stored).text());
        if (first.kind() != Kind.INVALID) {
            assertEquals(first, SkinSource.parse(stored));
        }
    }

    @Test
    void tooLongForThePacketIsRefused() {
        SkinSource source = SkinSource.parse("data:image/png;base64," + "A".repeat(SkinSource.MAX_LENGTH));
        assertEquals(new SkinSource(Kind.INVALID, "too_long"), source);
    }
}
