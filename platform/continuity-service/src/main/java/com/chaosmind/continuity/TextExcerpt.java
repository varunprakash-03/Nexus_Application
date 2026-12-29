package com.chaosmind.continuity;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.regex.Pattern;

record TextExcerpt(String quote, int line, boolean firstChunk) {
    TextExcerpt(String quote, int line) {
        this(quote, line, true);
    }
    private static Optional<String> decode(byte[] bytes) {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException invalid) {
            return Optional.empty();
        }
        return text.indexOf('\0') >= 0 ? Optional.empty() : Optional.of(text);
    }

    static void chunks(byte[] bytes, Consumer<TextExcerpt> sink) {
        decode(bytes).ifPresent(text -> {
            int line = 1;
            for (int start = 0; start < text.length();) {
                int end = Math.min(start + 384, text.length());
                if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) end++;
                String quote = text.substring(start, end);
                if (!quote.isBlank()) sink.accept(new TextExcerpt(quote, line, start == 0));
                if (end == text.length()) break;
                int next = end - 64;
                if (Character.isLowSurrogate(text.charAt(next))) next++;
                line += breaks(text, start, next);
                start = next;
            }
        });
    }

    static Optional<TextExcerpt> first(byte[] bytes, Pattern phrase) {
        String text = decode(bytes).orElse("");
        var match = phrase.matcher(text);
        if (!match.find()) return Optional.empty();
        int start = Math.max(0, match.start() - 120);
        int end = Math.min(text.length(), match.end() + 120);
        if (Character.isLowSurrogate(text.charAt(start))) start--;
        if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) end++;
        return Optional.of(new TextExcerpt(text.substring(start, end), 1 + breaks(text, 0, match.start())));
    }

    private static int breaks(String text, int start, int end) {
        int line = 0;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c == '\n' || (c == '\r' && text.charAt(i + 1) != '\n')) line++;
        }
        return line;
    }
}
