package com.chaosmind.continuity;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.slf4j.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class Synchronizer {
    private static final Logger log = LoggerFactory.getLogger(Synchronizer.class);
    private final Source source;
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;

    Synchronizer(Source source, JdbcTemplate db, TransactionTemplate transactions) {
        this.source = source;
        this.db = db;
        this.transactions = transactions;
    }

    @Scheduled(fixedDelayString = "${sync.delay:PT1M}", initialDelayString = "${sync.initial:PT2S}")
    synchronized void synchronize() {
        Instant now = Instant.now();
        List<Source.Entry> catalog;
        try {
            catalog = source.catalog();
        } catch (SQLException unavailable) {
            db.update("update sync_state set sync_status='SOURCE_UNAVAILABLE'");
            log.warn("Catalog unavailable, retaining previous snapshot");
            return;
        }
        var selected = Selection.choose(catalog, now, Selection.BUDGET);
        Map<Source.Entry, byte[]> verified = new LinkedHashMap<>();
        for (var entry : selected) {
            var cached = db.query("select body from copies where id=? and revision=? and checksum=?",
                    (row,n) -> row.getBytes(1), entry.id(), entry.revision(), entry.checksum());
            try {
                byte[] bytes = cached.isEmpty() || !Selection.matches(cached.getFirst(), entry.checksum())
                        ? source.read(entry) : cached.getFirst();
                if (bytes.length == entry.size() && Selection.matches(bytes, entry.checksum())) {
                    verified.put(entry, bytes);
                } else {
                    log.warn("Invalid content for document {}", entry.id());
                }
            } catch (java.io.IOException | software.amazon.awssdk.core.exception.SdkException ex) {
                log.warn("Source file unavailable for document {}", entry.id());
            }
        }
        transactions.executeWithoutResult(tx -> {
            // Reconcile the complete selection, including an authoritative empty catalog.
            Set<UUID> keep = new HashSet<>();
            verified.forEach((entry, bytes) -> {
                keep.add(entry.id());
                db.update("""
                        insert into copies(id,revision,filename,owner_id,content_type,modified_at,checksum,body)
                        values (?,?,?,?,?,?,?,?)
                        on conflict(id) do update set revision=excluded.revision, filename=excluded.filename,
                        owner_id=excluded.owner_id, content_type=excluded.content_type, modified_at=excluded.modified_at,
                        checksum=excluded.checksum, body=excluded.body
                        where copies is distinct from excluded
                        """, entry.id(), entry.revision(), entry.filename(), entry.owner(), entry.type(),
                        Timestamp.from(entry.modified()), entry.checksum(), bytes);
            });
            for (UUID id : db.queryForList("select id from copies", UUID.class)) {
                if (!keep.contains(id)) db.update("delete from copies where id=?", id);
            }
            db.update("update sync_state set checked_at=?, sync_status=?, skipped=?",
                    Timestamp.from(now), verified.size()==selected.size() ? "SYNCED" : "PARTIAL",
                    catalog.size() - verified.size());
        });
    }
}
