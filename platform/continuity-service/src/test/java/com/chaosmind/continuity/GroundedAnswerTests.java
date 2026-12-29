package com.chaosmind.continuity;

import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import static com.chaosmind.continuity.BackupController.Passage;

class GroundedAnswerTests {
    private final Passage source = new Passage(UUID.randomUUID(), 4, "policy.txt",
            "Check the guidelines.\r\nEmployees cannot claim travel costs without receipts.", 8);

    @Test
    void restoresContextAndUsesServerCitation() {
        var answer = GroundedAnswer.verify(source, false, "claim travel costs");
        assertEquals("Employees cannot claim travel costs without receipts.", answer.text());
        assertEquals(source.id(), answer.id());
        assertEquals(4, answer.revision());
        assertEquals(9, answer.line());
        assertNull(answer.forQuestion("How much can I claim?").text());
    }

    @Test
    void rejectsFabricationsTruncatedAndAmbiguousMatches() {
        for (String proposal : new String[]{"", "unknown", "claim travel costs freely", "guidelines",
                "cost", "receipts. [2]", "<script>alert(1)</script>"}) {
            assertNull(GroundedAnswer.verify(source, false, proposal).text());
        }
        var repeated = new Passage(source.id(), 1, "p.txt", "Travel is allowed. Travel is prohibited.", 1);
        assertNull(GroundedAnswer.verify(repeated, true, "Travel").text());
        assertEquals("unavailable", GroundedAnswer.verify(source, true, null).status());
    }
}
