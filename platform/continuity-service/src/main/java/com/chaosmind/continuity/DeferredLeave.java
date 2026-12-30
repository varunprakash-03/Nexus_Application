package com.chaosmind.continuity;

import java.security.Principal;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/backup/leave")
class DeferredLeave {
    record Form(LocalDate starts, LocalDate ends, String reason) {}
    record Event(int attempt, String status, String detail, Instant recordedAt) {}
    record Receipt(UUID id, LocalDate starts, LocalDate ends, String status, UUID leaveId,
                   Instant nextAttempt, List<Event> history) {}
    record Inbox(String token, boolean recoveryEnabled, List<Receipt> requests) {}
    private final JdbcTemplate db;
    private final boolean enabled;

    DeferredLeave(JdbcTemplate db, @Value("${CM_RECOVERY_KEY:}") String key) {
        this.db = db;
        enabled = key.length() >= 32;
    }

    private static String employee(Principal user) {
        if (user == null || !"employee".equals(user.getName()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return user.getName();
    }

    @GetMapping
    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    Inbox inbox(Principal user, CsrfToken token) {
        var requests = db.query("""
                select id,starts,ends,status,leave_id,next_attempt from deferred_leave
                where actor=? order by created_at desc limit 30
                """, (r,n) -> {
            UUID id = r.getObject("id",UUID.class);
            var events = db.query("select * from leave_events where request_id=? order by attempt",
                    (e,i) -> new Event(e.getInt("attempt"),e.getString("status"),e.getString("detail"),
                            e.getTimestamp("recorded_at").toInstant()),id);
            var due = r.getTimestamp("next_attempt");
            return new Receipt(id,r.getObject("starts",LocalDate.class),r.getObject("ends",LocalDate.class),
                    r.getString("status"),r.getObject("leave_id",UUID.class),due==null?null:due.toInstant(),events);
        }, employee(user));
        return new Inbox(token.getToken(),enabled,requests);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    Map<String,UUID> save(Principal user, @RequestHeader("Idempotency-Key") UUID id,
                          @RequestBody Form form) {
        String actor = employee(user);
        if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        if (form.starts()==null || form.ends()==null || form.ends().isBefore(form.starts())
                || form.reason()==null || form.reason().isBlank() || form.reason().length()>300
                || form.reason().indexOf(0)>=0 || form.ends().getYear()>9999)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String reason = form.reason().strip();
        int created = db.update("""
                insert into deferred_leave(id,actor,starts,ends,reason) values(?,?,?,?,?)
                on conflict(id) do nothing
                """,id,actor,form.starts(),form.ends(),reason);
        if (created == 1) {
            if (form.starts().isBefore(LocalDate.now())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            audit(db,id);
        } else if (!Boolean.TRUE.equals(db.queryForObject("""
                select exists(select from deferred_leave where id=? and actor=? and starts=? and ends=? and reason=?)
                """,Boolean.class,id,actor,form.starts(),form.ends(),reason))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return Map.of("id",id);
    }

    static void audit(JdbcTemplate db, UUID id) {
        db.update("""
                insert into leave_events(request_id,attempt,status,detail)
                select id,attempts,status,detail from deferred_leave where id=?
                """,id);
    }
}
