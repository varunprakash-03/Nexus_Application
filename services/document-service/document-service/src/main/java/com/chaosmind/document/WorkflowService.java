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
    record Application(@NotNull @FutureOrPresent LocalDate starts, @NotNull LocalDate ends,
                       @NotBlank @Size(max=300) String reason) {}
    record Leave(UUID id, String employee, String name, LocalDate starts, LocalDate ends,
                 String reason, String status, String decidedBy) {}
    enum Outcome { APPROVED, REJECTED }
    private final JdbcTemplate db;

    WorkflowService(JdbcTemplate db) {
        this.db = db;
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
    UUID submit(String actor, Application request) {
        if (request.ends().isBefore(request.starts())) throw new ResponseStatusException(BAD_REQUEST);
        db.queryForObject("select username from employees where username=? and manager is not null for update",
                (rs,n) -> rs.getString(1), actor);
        if (Boolean.TRUE.equals(db.queryForObject("""
                select exists(select from leave_requests where employee=? and status <> 'REJECTED'
                              and starts <= ? and ends >= ?)
                """, Boolean.class, actor, request.ends(), request.starts()))) {
            throw new ResponseStatusException(CONFLICT, "Overlapping leave");
        }
        UUID id = UUID.randomUUID();
        db.update("insert into leave_requests(id,employee,starts,ends,reason) values(?,?,?,?,?)",
                id, actor, request.starts(), request.ends(), request.reason().strip());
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
