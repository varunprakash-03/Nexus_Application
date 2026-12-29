package com.chaosmind.incidents;

import io.micrometer.core.instrument.*;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class IncidentDetector {
    private static final Logger log = LoggerFactory.getLogger(IncidentDetector.class);
    private final Monitor nexus = new Monitor("nexus-health");
    private final Monitor storage = new Monitor("object-storage");
    private final Monitor backup = new Monitor("backup-login");
    private final Deque<Monitor.Incident> resolved = new ArrayDeque<>();
    private final Probe probe;
    private final MeterRegistry metrics;
    private final URI nexusHealth;
    private final URI backupLogin;
    private final URI storageHealth;

    IncidentDetector(Probe probe, MeterRegistry metrics,
            @Value("${probe.nexus:http://127.0.0.1:18082/actuator/health}") URI nexusHealth,
            @Value("${probe.backup:http://127.0.0.1:18083/login}") URI backupLogin,
            @Value("${probe.storage:http://127.0.0.1:18082/api/health/storage}") URI storageHealth) {
        this.storageHealth = storageHealth;
        this.nexusHealth = nexusHealth;
        this.backupLogin = backupLogin;
        this.probe = probe;
        this.metrics = metrics;
        for (Monitor monitor : List.of(nexus, storage, backup)) {
            String name = monitor.status().target();
            Gauge.builder("chaosmind.incident.active", monitor, m -> m.status().active() == null ? 0 : 1)
                    .tag("target", name).register(metrics);
            Gauge.builder("chaosmind.probe.last.timestamp.seconds", monitor, m -> {
                Instant checked = m.status().checkedAt();
                return checked == null ? 0 : checked.getEpochSecond();
            }).tag("target", name).register(metrics);
            Gauge.builder("chaosmind.probe.state", monitor, m -> switch (m.status().state()) {
                case UNKNOWN -> 0;
                case HEALTHY -> 1;
                case DEGRADED -> 2;
                case UNAVAILABLE -> 3;
                case RECOVERING -> 4;
            }).tag("target", name).register(metrics);
            metrics.counter("chaosmind.incidents.opened", "target", name);
        }
    }

    @Scheduled(fixedDelayString = "PT5S")
    void checkNexus() throws InterruptedException {
        sample(nexus, nexusHealth, true);
    }

    @Scheduled(fixedDelayString = "PT5S")
    void checkStorage() throws InterruptedException {
        sample(storage, storageHealth, true);
    }

    @Scheduled(fixedDelayString = "PT5S")
    void checkBackup() throws InterruptedException {
        sample(backup, backupLogin, false);
    }

    void sample(Monitor monitor, URI uri, boolean actuator) throws InterruptedException {
        var timer = io.micrometer.core.instrument.Timer.start(metrics);
        var signal = probe.check(uri, actuator);
        String target = monitor.status().target();
        timer.stop(metrics.timer("chaosmind.probe", "target", target, "signal", signal.name()));
        record(monitor, signal, Instant.now());
    }

    private synchronized void record(Monitor monitor, Monitor.Signal signal, Instant now) {
        var event = monitor.observe(signal, now);
        if (event == null) return;
        if (event.resolved() == null) {
            metrics.counter("chaosmind.incidents.opened", "target", event.target()).increment();
        } else {
            resolved.addFirst(event);
            if (resolved.size() > 100) resolved.removeLast();
        }
        log.atInfo().addKeyValue("incident", event.id()).addKeyValue("target", event.target())
                .addKeyValue("signal", signal).log(event.resolved() == null ? "Incident opened" : "Incident resolved");
    }

    @GetMapping("/status")
    synchronized List<Monitor.Status> status() {
        return List.of(nexus.status(), storage.status(), backup.status());
    }

    @GetMapping("/incidents")
    synchronized List<Monitor.Incident> incidents() {
        List<Monitor.Incident> events = new ArrayList<>();
        for (var item : status()) if (item.active() != null) events.add(item.active());
        events.addAll(resolved);
        return events;
    }
}
