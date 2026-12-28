package com.chaosmind.document;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.*;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.concurrent.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class UploadJournalTests extends IntegrationEnvironment {
    @Autowired UploadJournal journal;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate transactions;

    @Test
    void expiredReservationFencesLatePublisher() {
        var old = new DocumentVersion("late.txt", "text/plain", 1, "a".repeat(64));
        old.document.ownerId = "employee";
        old.requestId = java.util.UUID.randomUUID();
        String replacement = java.util.UUID.randomUUID().toString();
        assertNull(journal.reserve("employee", old.requestId, "same", old.objectKey));
        journal.begin(old.objectKey);
        assertEquals(1, db.update("update upload_requests set lease_until=now() where request_id=?", old.requestId));
        assertNull(journal.reserve("employee", old.requestId, "same", replacement));
        var conflict = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> journal.publish(old));
        assertEquals(409, conflict.getStatusCode().value());
        assertEquals(0, db.queryForObject("select count(*) from document_versions where object_key=?",
                Integer.class, old.objectKey));
        assertEquals(replacement, db.queryForObject("select object_key from upload_requests where request_id=?",
                String.class, old.requestId));
        db.update("delete from pending_uploads where object_key=?", old.objectKey);
        db.update("delete from upload_requests where request_id=? and object_key=?", old.requestId, replacement);
    }

    @Test
    void cleanupWaitsForInFlightPublisherAndClaimsAfterRollback() throws Exception {
        var version = new DocumentVersion("race.txt", "text/plain", 1, "a".repeat(64));
        version.document.ownerId = "employee";
        String key = version.objectKey;
        journal.begin(key);
        db.update("update pending_uploads set eligible_at = now() where object_key = ?", key);
        try (var worker = Executors.newSingleThreadExecutor()) {
            Future<Boolean> result = transactions.execute(status -> {
                status.setRollbackOnly(); // Never commit metadata for this synthetic object.
                journal.publish(version);
                var claim = worker.submit(() -> journal.claim(key));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!db.queryForObject("""
                        select exists (select from pg_stat_activity
                            where pg_backend_pid() = any(pg_blocking_pids(pid)))
                        """, Boolean.class)) {
                    assertFalse(claim.isDone(), "Cleanup returned before publication resolved");
                    assertTrue(System.nanoTime() < deadline, "No blocked PostgreSQL session observed");
                    java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
                }
                return claim;
            });
            assertTrue(result.get(5, TimeUnit.SECONDS));
        }
        journal.complete(key);
    }

    @Test
    void constraintFailureRestoresPendingRowAndClaimBlocksLatePublication() {
        var version = new DocumentVersion("test.txt", "text/plain", 1, "invalid");
        version.document.ownerId = "employee";
        String key = version.objectKey;
        journal.begin(key);
        assertFalse(journal.claim(key));
        assertThrows(DataIntegrityViolationException.class, () -> journal.publish(version));
        assertEquals(1, db.update("update pending_uploads set eligible_at = now() where object_key = ?", key));
        assertTrue(journal.claim(key));
        assertFalse(journal.claim(key));
        var late = new DocumentVersion("test.txt", "text/plain", 1, "a".repeat(64));
        late.objectKey = key;
        assertThrows(DataAccessResourceFailureException.class, () -> journal.publish(late));
        journal.complete(key);
        assertEquals(0, db.queryForObject("select count(*) from pending_uploads where object_key = ?",
                Integer.class, key));
    }
}
