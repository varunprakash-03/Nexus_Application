package com.chaosmind.continuity;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static com.chaosmind.continuity.BackupController.Passage;
import static org.junit.jupiter.api.Assertions.*;

class QuestionSearchTests {
    private final Passage medical = passage("Submit receipts to claim medical reimbursement.");
    private final Passage leave = passage("Annual leave requires approval.");
    private final Passage password = passage("Update your password weekly.");

    private Passage passage(String quote) {
        return new Passage(UUID.randomUUID(), 2, "policy.txt", quote, 1);
    }

    @Test
    void missingWorkerUsesKeywordsAndDeduplicates() {
        var search = new QuestionSearch("How do I claim medical reimbursement?");
        for (int i=0; i<50; i++) search.add(leave);
        search.add(medical);
        search.add(medical);
        var result = search.rank("missing");
        assertTrue(result.limited());
        assertEquals("keywords", result.mode());
        assertEquals("unavailable", result.answer().status());
        assertEquals(List.of(medical), result.documents());
    }

    @Test
    void overlappingChunksPreserveLineReferences() {
        List<TextExcerpt> chunks = new ArrayList<>();
        TextExcerpt.chunks(("x".repeat(318)+"\r\n"+"a".repeat(60)+"medical reimbursement").getBytes(),
                chunks::add);
        assertEquals(2, chunks.size());
        assertEquals(2, chunks.getLast().line());
        assertTrue(chunks.getLast().quote().contains("medical reimbursement"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named="CM_TEST_ANSWERS", matches="true")
    void ambiguousAndUnsupportedAnswers() {
        var search = new QuestionSearch("How do I get paid back for a doctor visit?");
        search.add(medical);
        String home = System.getenv("CM_EMBEDDING_HOME");
        assertEquals("insufficient",search.rank(home).answer().status());
        search.add(passage(medical.quote()));
        assertEquals("ambiguous",search.rank(home).answer().status());
    }

    @Test
    @EnabledIfEnvironmentVariable(named="CM_TEST_EMBEDDINGS", matches="true")
    void localParaphrases() {
        for (var example : Map.of("How do I get paid back for a doctor visit?", medical,
                "Who authorizes my vacation?", leave, "How often must I change my login credentials?", password)
                .entrySet()) {
            var search = new QuestionSearch(example.getKey());
            List.of(password, leave, medical).forEach(search::add);
            assertTrue(search.rank(null).documents().isEmpty());
            var result = search.rank(System.getenv("CM_EMBEDDING_HOME"));
            assertEquals("hybrid", result.mode());
            assertEquals(example.getValue(), result.documents().getFirst());
        }
    }
}
