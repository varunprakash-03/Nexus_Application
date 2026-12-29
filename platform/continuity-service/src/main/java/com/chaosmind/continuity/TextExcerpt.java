package com.chaosmind.continuity;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;

record TextExcerpt(String quote, int line) {
    static Optional<TextExcerpt> first(byte[] bytes, Pattern phrase) {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException invalid) {
            return Optional.empty();
        }
        if (text.indexOf('\0') >= 0) return Optional.empty();
        var match = phrase.matcher(text);
        if (!match.find()) return Optional.empty();
        int start = Math.max(0, match.start() - 120);
        int end = Math.min(text.length(), match.end() + 120);
        if (Character.isLowSurrogate(text.charAt(start))) start--;
        if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) end++;
        int line = 1;
        for (int i = 0; i < match.start(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || (c == '\r' && text.charAt(i + 1) != '\n')) line++;
        }
        return Optional.of(new TextExcerpt(text.substring(start, end), line));
    }
}
