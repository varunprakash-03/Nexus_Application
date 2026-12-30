package com.chaosmind.continuity;

import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/backup")
class BackupController {
    record Item(UUID id, String filename, int revision, String owner, Instant modifiedAt, int sizeBytes, String checksum) {}
    record Snapshot<T>(Instant checkedAt, String status, int skipped, boolean expired, List<T> documents) {
        <R> Snapshot<R> withResults(List<R> results) {
            return new Snapshot<>(checkedAt, status, skipped, expired, results);
        }
    }
    record Passage(UUID id, int revision, String filename, String quote, int line) {}
    record QuestionResponse(Snapshot<Passage> snapshot, String mode, boolean limited, GroundedAnswer answer) {}
    private static final String TEXT_FILES = """
            select id, revision, filename, body, checksum from copies
            where lower(trim(split_part(content_type,';',1)))='text/plain'
            order by modified_at desc,id
            """;

    private final JdbcTemplate db;

    BackupController(JdbcTemplate db) {
        this.db = db;
    }

    private <T> Snapshot<T> state() {
        return db.queryForObject("""
                select *, checked_at is null or checked_at <= now()-interval '24 hours' as expired
                from sync_state
                """, (rs,n) -> new Snapshot<T>(rs.getTimestamp("checked_at")==null ? null :
                rs.getTimestamp("checked_at").toInstant(), rs.getString("sync_status"),
                rs.getInt("skipped"), rs.getBoolean("expired"), List.of()));
    }

    @GetMapping
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    Snapshot<Item> search(@RequestParam(defaultValue="") String q) {
        if (q.length()>150) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Snapshot<Item> state = state();
        if (state.expired()) return state;
        var documents = db.query("""
                select id,filename,revision,owner_id,modified_at,octet_length(body),checksum from copies
                where strpos(lower(filename),lower(?))>0 order by modified_at desc,id
                """, (rs,n) -> new Item(rs.getObject(1,UUID.class),rs.getString(2),rs.getInt(3),
                rs.getString(4),rs.getTimestamp(5).toInstant(),rs.getInt(6),rs.getString(7)), q.strip());
        return state.withResults(documents);
    }

    @GetMapping("/passages")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    Snapshot<Passage> passages(@RequestParam String q) {
        if (q.length()>150 || q.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Snapshot<Passage> state = state();
        if (state.expired()) return state;
        Pattern phrase = Pattern.compile(q.strip(), Pattern.LITERAL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        List<Passage> results = new ArrayList<>();
        db.query(TEXT_FILES, rs -> {
            while (results.size() < 10 && rs.next()) {
                byte[] bytes = rs.getBytes("body");
                if (!Selection.matches(bytes, rs.getString("checksum"))) continue;
                var excerpt = TextExcerpt.first(bytes, phrase);
                if (excerpt.isPresent()) {
                    results.add(new Passage(rs.getObject("id", UUID.class), rs.getInt("revision"),
                            rs.getString("filename"), excerpt.get().quote(), excerpt.get().line()));
                }
            }
            return results;
        });
        return state.withResults(results);
    }

    @GetMapping("/questions")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    QuestionResponse questions(@RequestParam String q) {
        if (q.length()>150 || q.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Snapshot<Passage> state = state();
        if (state.expired()) return new QuestionResponse(state, "expired", false, null);
        var search = new QuestionSearch(q);
        db.query(TEXT_FILES, rs -> {
            byte[] body = rs.getBytes("body");
            if (!Selection.matches(body, rs.getString("checksum"))) return;
            UUID id = rs.getObject("id", UUID.class);
            int revision = rs.getInt("revision");
            String name = rs.getString("filename");
            TextExcerpt.chunks(body, e -> search.add(new Passage(id, revision, name, e.quote(), e.line()), e.firstChunk()));
        });
        var result = search.rank(System.getenv("CM_EMBEDDING_HOME"));
        if (!state.checkedAt().plusSeconds(86400).isAfter(Instant.now())) {
            return new QuestionResponse(new Snapshot<>(state.checkedAt(), state.status(), state.skipped(),
                    true, List.of()), "expired", false, null);
        }
        return new QuestionResponse(state.withResults(result.documents()), result.mode(), result.limited(), result.answer());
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
