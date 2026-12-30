package com.chaosmind.document;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class PortalController {
    private final EmployeeService employees;
    private final WorkflowService workflows;

    PortalController(EmployeeService employees, WorkflowService workflows) {
        this.employees = employees;
        this.workflows = workflows;
    }

    @GetMapping("/csrf")
    Map<String,String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken());
    }

    @GetMapping("/me")
    EmployeeService.Profile profile() {
        return employees.current();
    }

    @GetMapping("/leave")
    List<WorkflowService.Leave> leave() {
        return workflows.visible(EmployeeService.actor());
    }

    @PostMapping("/leave")
    @ResponseStatus(HttpStatus.CREATED)
    UUID submit(@Valid @RequestBody WorkflowService.Application request,
                @RequestHeader(value="Idempotency-Key",required=false) UUID key) {
        var employee = employees.current();
        if (employee.manager() == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return workflows.submit(employee.username(), request, key);
    }

    @PostMapping(value="/recovery/leave", produces="text/plain")
    @ResponseStatus(HttpStatus.CREATED)
    String recover(@Valid @RequestBody WorkflowService.Application request,
                   @RequestHeader("Idempotency-Key") UUID key) {
        return workflows.submit("employee", request, key).toString();
    }

    @GetMapping("/recovery/ready")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void ready() {
        workflows.checkDatabase();
    }

    record Decision(@NotNull WorkflowService.Outcome outcome) {}

    @PostMapping("/leave/{id}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decide(@PathVariable UUID id, @Valid @RequestBody Decision decision) {
        workflows.decide(EmployeeService.actor(), id, decision.outcome());
    }
}
