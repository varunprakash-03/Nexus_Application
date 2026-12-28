package com.chaosmind.continuity;

import java.time.Instant;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/backup")
class BackupController {
    record Item(UUID id, String filename, int revision, String owner, Instant modifiedAt, int sizeBytes, String checksum) {}
    record Snapshot(Instant checkedAt, String status, int skipped, boolean expired, List<Item> documents) {}

    private final JdbcTemplate db;

    BackupController(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    Snapshot search(@RequestParam(defaultValue="") String q) {
        if (q.length()>150) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var state = db.queryForObject("""
                select *, checked_at is null or checked_at <= now()-interval '24 hours' as expired
                from sync_state
                """, (rs,n) -> new Snapshot(rs.getTimestamp("checked_at")==null ? null :
                rs.getTimestamp("checked_at").toInstant(), rs.getString("sync_status"),
                rs.getInt("skipped"), rs.getBoolean("expired"), List.of()));
        if (state.expired()) return state;
        var documents = db.query("""
                select id,filename,revision,owner_id,modified_at,octet_length(body),checksum from copies
                where strpos(lower(filename),lower(?))>0 order by modified_at desc,id
                """, (rs,n) -> new Item(rs.getObject(1,UUID.class),rs.getString(2),rs.getInt(3),
                rs.getString(4),rs.getTimestamp(5).toInstant(),rs.getInt(6),rs.getString(7)), q.strip());
        return new Snapshot(state.checkedAt(), state.status(), state.skipped(), false, documents);
    }

    @GetMapping("/{id}/{revision}/download")
    ResponseEntity<byte[]> download(@PathVariable UUID id, @PathVariable int revision) {
        return db.query("""
                select filename,body,checksum from copies cross join sync_state
                where id=? and revision=? and checked_at > now()-interval '24 hours'
                """, (rs,n) -> {
                    byte[] bytes = rs.getBytes(2);
                    if (!Selection.matches(bytes,rs.getString(3))) {
                        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
                    }
                    return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                            .header(HttpHeaders.CONTENT_DISPOSITION,
                                    ContentDisposition.attachment().filename(rs.getString(1)).build().toString())
                            .body(bytes);
                }, id,revision).stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
