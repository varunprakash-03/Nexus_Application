package com.chaosmind.continuity;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@Component
class LeaveRecovery {
    record Pending(UUID id, int attempts, DeferredLeave.Form form) {}
    record Result(UUID leaveId, String detail, boolean retry) {}

    private final JdbcTemplate db;
    private final TransactionTemplate transactions;
    private final String key;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    @Value("${recovery.lab:false}")
    private boolean lab;

    URI nexus() {
        return URI.create(lab ? "http://nexus:18080" : "http://127.0.0.1:18082");
    }

    LeaveRecovery(JdbcTemplate db, TransactionTemplate transactions, ObjectMapper json,
                  @Value("${CM_RECOVERY_KEY:}") String key) {
        this.db = db;
        this.transactions = transactions;
        this.json = json;
        this.key = key;
    }

    @Scheduled(fixedDelayString="PT10S", initialDelayString="${recovery.initial:PT10S}")
    void poll() {
        if (key.length()<32 || !Boolean.TRUE.equals(db.queryForObject(
                "select exists(select from deferred_leave where next_attempt<=now())",Boolean.class))) return;
        try {
            var check = HttpRequest.newBuilder(nexus().resolve("/api/recovery/ready"))
                    .timeout(Duration.ofSeconds(3)).GET().build();
            if (http.send(check,HttpResponse.BodyHandlers.discarding()).statusCode()!=204) return;
            processOne();
        } catch (IOException offline) {
            // An offline primary does not consume a submission attempt.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    void processOne() {
        transactions.executeWithoutResult(tx -> {
            var pending = db.query("""
                    select * from deferred_leave where actor='employee' and status in ('QUEUED','RETRY')
                    and attempts<5 and next_attempt<=now()
                    order by next_attempt,id limit 1 for update skip locked
                    """, (r,n) -> new Pending(r.getObject("id",UUID.class),r.getInt("attempts"),
                    new DeferredLeave.Form(r.getObject("starts",LocalDate.class),
                            r.getObject("ends",LocalDate.class),r.getString("reason"))));
            if (pending.isEmpty()) return;
            var row = pending.getFirst();
            Result outcome = deliver(row);
            int attempt = row.attempts()+1;
            boolean retry = outcome.retry() && attempt<5;
            String status = outcome.leaveId()!=null ? "SUBMITTED" : retry ? "RETRY" : "REVIEW";
            db.update("""
                    update deferred_leave set status=?, attempts=?, leave_id=?, detail=?,
                    next_attempt=case when ? then clock_timestamp()+? * interval '1 second' end where id=?
                    """,status,attempt,outcome.leaveId(),outcome.detail(),retry,10 << row.attempts(),row.id());
            DeferredLeave.audit(db,row.id());
        });
    }

    Result deliver(Pending row) {
        var request = HttpRequest.newBuilder(nexus().resolve("/api/recovery/leave"))
                .timeout(Duration.ofSeconds(5)).header("X-Recovery-Key",key)
                .header("Idempotency-Key",row.id().toString()).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(row.form()))).build();
        try {
            var response = http.send(request,HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();
            if (code==201) {
                var id = UUID.fromString(response.body());
                if (id.toString().equals(response.body())) return new Result(id,"RECEIVED",false);
                return new Result(null,"UNCONFIRMED",true);
            }
            return switch (code) {
                case 400 -> new Result(null,"INVALID_OR_PAST",false);
                case 401,403 -> new Result(null,"ACCESS_DENIED",false);
                case 409 -> new Result(null,"CONFLICT",false);
                default -> new Result(null,"UNCONFIRMED",code>=500 || code==408 || code==429);
            };
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Leave submission interrupted");
        } catch (IOException | IllegalArgumentException failure) {
            return new Result(null,"UNCONFIRMED",true);
        }
    }
}
