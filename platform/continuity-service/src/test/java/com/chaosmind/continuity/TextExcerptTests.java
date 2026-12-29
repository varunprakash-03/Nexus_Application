package com.chaosmind.continuity;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextExcerptTests {
    private final Pattern phrase = Pattern.compile("leave", Pattern.LITERAL);

    @Test
    void preservesUnicodeAndReportsMatchLine() {
        String before = "😀" + "a".repeat(119);
        String after = "b".repeat(119) + "😀";
        String text = "header\r\nfee\rtax\n" + before + "leave" + after + "leave";
        assertEquals(new TextExcerpt(before + "leave" + after, 4),
                TextExcerpt.first(text.getBytes(StandardCharsets.UTF_8), phrase).orElseThrow());
    }

    @Test
    void rejectsMalformedAndBinaryTextEvenAfterMatch() {
        for (byte suffix : new byte[]{0, (byte)0xff}) {
            assertTrue(TextExcerpt.first(new byte[]{'l','e','a','v','e',suffix}, phrase).isEmpty());
        }
    }
}
