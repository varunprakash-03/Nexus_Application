package com.chaosmind.document;

import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.dao.DataAccessResourceFailureException;

@Service
class UploadJournal {
    private final JdbcTemplate db;
    private final Versions versions;

    UploadJournal(JdbcTemplate db, Versions versions) {
        this.db = db;
        this.versions = versions;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void begin(String key) {
        db.update("insert into pending_uploads(object_key) values (?)", key);
    }

    @Transactional
    Metadata reserve(String actor, UUID key, String fingerprint, String objectKey) {
        int reserved = db.update("""
                insert into upload_requests(actor,request_id,fingerprint,object_key) values(?,?,?,?)
                on conflict(actor,request_id) do update set
                  lease_until=now()+interval '2 minutes', object_key=excluded.object_key
                where upload_requests.version_id is null and upload_requests.lease_until <= now()
                  and upload_requests.fingerprint=excluded.fingerprint
                """, actor, key, fingerprint, objectKey);
        if (reserved == 1) return null;
        UUID prior = db.queryForObject("""
                select case when fingerprint=? then version_id end from upload_requests
                where actor=? and request_id=?
                """, UUID.class, fingerprint, actor, key);
        if (prior == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Key in use");
        return Metadata.from(versions.findById(prior).orElseThrow());
    }

    void release(String objectKey) {
        db.update("update upload_requests set lease_until=now() where object_key=? and version_id is null", objectKey);
    }

    private Metadata finish(DocumentVersion version) {
        versions.saveAndFlush(version);
        if (version.requestId != null && db.update("""
                update upload_requests set version_id=? where object_key=? and request_id=? and version_id is null
                """, version.id, version.objectKey, version.requestId) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Upload superseded");
        }
        return Metadata.from(version);
    }

    @Transactional
    Metadata publish(DocumentVersion version) {
        consume(version.objectKey);
        return finish(version);
    }

    @Transactional
    Metadata publishRevision(UUID id, DocumentVersion version) {
        consume(version.objectKey);
        Document parent = versions.lockDocument(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        // Read the maximum in a separate statement after any previous writer commits.
        version.revision = Math.incrementExact(versions.highestRevision(id));
        version.document = parent;
        version.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        parent.updatedAt = version.createdAt;
        return finish(version);
    }

    private void consume(String key) {
        int removed = db.update("delete from pending_uploads where object_key = ? and not abandoned",
                key);
        if (removed != 1) {
            throw new DataAccessResourceFailureException("Upload expired before publication");
        }
    }

    List<String> due() {
        return db.queryForList("""
                select object_key from pending_uploads where eligible_at <= now()
                order by eligible_at limit 25
                """, String.class);
    }

    // Commit abandonment before contacting storage. A delayed publisher can no longer win.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    boolean claim(String key) {
        return db.update("""
                update pending_uploads set abandoned = true, eligible_at = now() + interval '10 minutes'
                where object_key = ? and eligible_at <= now()
                  and not exists (select 1 from document_versions where object_key = ?)
                """, key, key) == 1;
    }

    void complete(String key) {
        db.update("delete from pending_uploads where object_key = ? and abandoned", key);
    }
}
