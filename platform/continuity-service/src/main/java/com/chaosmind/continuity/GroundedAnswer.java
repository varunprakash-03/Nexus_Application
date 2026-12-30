package com.chaosmind.continuity;

import java.text.BreakIterator;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import static com.chaosmind.continuity.BackupController.Passage;

record GroundedAnswer(String status, String text, UUID id, Integer revision, Integer line) {
    private static final Pattern QUANTITY = Pattern.compile("\\bhow (many|much|long)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("\\d|\\b(one|two|three|four|five|six|seven|eight|nine|ten)\\b",
            Pattern.CASE_INSENSITIVE);

    GroundedAnswer forQuestion(String question) {
        if (text != null && QUANTITY.matcher(question).find() && !NUMBER.matcher(text).find()) {
            return abstain("insufficient");
        }
        return this;
    }

    static GroundedAnswer abstain(String status) {
        return new GroundedAnswer(status, null, null, null, null);
    }

    // Keep qualifications and negation from the complete source sentence.
    static GroundedAnswer verify(Passage source, boolean firstChunk, String proposal) {
        if (proposal == null) return abstain("unavailable");
        String fragment = proposal.strip();
        if (fragment.isEmpty() || fragment.length() > 240 || fragment.equalsIgnoreCase("unknown")
                || fragment.codePoints().noneMatch(Character::isLetterOrDigit)) return abstain("insufficient");
        var pattern = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(fragment) + "(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        String quote = source.quote();
        var sentences = BreakIterator.getSentenceInstance(Locale.ENGLISH);
        sentences.setText(quote);
        GroundedAnswer match = null;
        for (int start = sentences.first(), end = sentences.next(); end != BreakIterator.DONE;
             start = end, end = sentences.next()) {
            String raw = quote.substring(start, end);
            String sentence = raw.strip();
            if (!pattern.matcher(sentence).find()) continue;
            if (match != null || !sentence.endsWith(".") || sentence.length() > 320
                    || (start == 0 && !firstChunk)) return abstain("insufficient");
            int offset = start + raw.indexOf(sentence);
            int line = source.line() + (int) Pattern.compile("\\R").matcher(quote.substring(0, offset)).results().count();
            match = new GroundedAnswer("supported", sentence, source.id(), source.revision(), line);
        }
        return match == null ? abstain("insufficient") : match;
    }
}
