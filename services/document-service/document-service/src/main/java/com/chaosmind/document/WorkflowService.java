package com.chaosmind.document;

import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
class WorkflowService {
    record Application(@NotNull LocalDate starts, @NotNull LocalDate ends,
                       @NotBlank @Size(max=300) String reason) {}
    record Leave(UUID id, String employee, String name, LocalDate starts, LocalDate ends,
                 String reason, String status, String decidedBy) {}
    enum Outcome { APPROVED, REJECTED }
    private final JdbcTemplate db;

    WorkflowService(JdbcTemplate db) {
        this.db = db;
    }

    void checkDatabase() {
        db.queryForObject("select count(*) from leave_requests where false", Long.class);
    }

    List<Leave> visible(String actor) {
        return db.query("""
                select r.*, e.full_name from leave_requests r join employees e on r.employee=e.username
                where e.username=? or e.manager=? order by r.created_at desc
                """, (rs,n) -> new Leave(rs.getObject("id", UUID.class), rs.getString("employee"),
                rs.getString("full_name"), rs.getObject("starts", LocalDate.class), rs.getObject("ends", LocalDate.class),
                rs.getString("reason"), rs.getString("status"), rs.getString("decided_by")), actor, actor);
    }

    @Transactional
    UUID submit(String actor, Application request, UUID key) {
        if (request.ends().isBefore(request.starts())) throw new ResponseStatusException(BAD_REQUEST);
        if (db.queryForList("""
                select username from employees where username=? and manager is not null
                and role='EMPLOYEE' for update
                """, String.class, actor).isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        if (key != null) {
            var previous = db.query("""
                    select id, starts, ends, reason from leave_requests where employee=? and request_key=?
                    """, (rs,n) -> {
                if (!request.starts().equals(rs.getObject("starts", LocalDate.class))
                        || !request.ends().equals(rs.getObject("ends", LocalDate.class))
                        || !request.reason().strip().equals(rs.getString("reason")))
                    throw new ResponseStatusException(CONFLICT);
                return rs.getObject("id", UUID.class);
            }, actor, key);
            if (!previous.isEmpty()) return previous.getFirst();
        }
        // A committed request can be retried after midnight. New leave must still be current.
        if (request.starts().isBefore(LocalDate.now())) throw new ResponseStatusException(BAD_REQUEST);
        if (Boolean.TRUE.equals(db.queryForObject("""
                select exists(select from leave_requests where employee=? and status <> 'REJECTED'
                              and starts <= ? and ends >= ?)
                """, Boolean.class, actor, request.ends(), request.starts()))) {
            throw new ResponseStatusException(CONFLICT, "Overlapping leave");
        }
        UUID id = UUID.randomUUID();
        db.update("insert into leave_requests(id,employee,starts,ends,reason,request_key) values(?,?,?,?,?,?)",
                id, actor, request.starts(), request.ends(), request.reason().strip(), key);
        return id;
    }

    void decide(String actor, UUID id, Outcome outcome) {
        int changed = db.update("""
                update leave_requests r set status=?, decided_by=?, decided_at=now()
                from employees e where r.id=? and r.status='PENDING' and e.username=r.employee
                and e.manager=? and r.employee<>?
                """, outcome.name(), actor, id, actor, actor);
        if (changed != 1) throw new ResponseStatusException(CONFLICT, "Request no longer eligible");
    }
}
