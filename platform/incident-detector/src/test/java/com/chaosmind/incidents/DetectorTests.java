package com.chaosmind.incidents;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.*;
import java.net.http.HttpClient;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static com.chaosmind.incidents.Monitor.Signal.*;
import static com.chaosmind.incidents.Monitor.State.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DetectorTests {
    private IncidentDetector detector(Probe probe, SimpleMeterRegistry metrics) {
        return new IncidentDetector(probe, metrics, URI.create("http://nexus/health"),
                URI.create("http://backup/login"), URI.create("http://nexus/api/health/storage"));
    }

    @Test
    void metricsSeparateAnUnobservedTargetFromADeadOne() throws Exception {
        var probe = mock(Probe.class);
        when(probe.check(any(), eq(true))).thenReturn(UNREACHABLE, UNREACHABLE, UNREACHABLE, OK, OK, OK);
        var metrics = new SimpleMeterRegistry();
        var detector = detector(probe, metrics);
        var state = metrics.get("chaosmind.probe.state").tag("target","nexus-health").gauge();
        assertEquals(0, state.value());
        for (int expected : new int[]{2, 2, 3, 4, 4, 1}) {
            detector.checkNexus();
            assertEquals(expected, state.value());
        }
        assertTrue(metrics.get("chaosmind.probe.last.timestamp.seconds").tag("target","nexus-health").gauge().value() > 0);
        assertEquals(0, metrics.get("chaosmind.probe.last.timestamp.seconds").tag("target","backup-login").gauge().value());
    }

    @Test
    void transientFailureAndInvalidCheckDoNotOpenAnIncident() {
        var monitor = new Monitor("test");
        for (var signal : java.util.List.of(DOWN, UNREACHABLE, INVALID, HTTP_ERROR, OK)) {
            assertNull(monitor.observe(signal, Instant.EPOCH));
        }
        assertEquals(HEALTHY,monitor.status().state());
    }

    @Test
    void partialOutageAndRelapseKeepOneIdUntilRecovery() throws Exception {
        var probe = mock(Probe.class);
        when(probe.check(any(),eq(true))).thenReturn(HTTP_ERROR, DOWN, UNREACHABLE, DOWN,
                OK, INVALID, OK, DOWN, OK, OK, OK);
        when(probe.check(any(),eq(false))).thenReturn(OK);
        var metrics = new SimpleMeterRegistry();
        var detector = detector(probe, metrics);
        detector.checkBackup();
        detector.checkNexus();
        detector.checkNexus();
        assertEquals(DEGRADED,detector.status().getFirst().state());
        assertTrue(detector.incidents().isEmpty());
        detector.checkNexus();
        var opened = detector.incidents().getFirst();
        assertEquals(UNAVAILABLE,detector.status().getFirst().state());
        assertEquals(HEALTHY,detector.status().getLast().state());
        for (int i=0; i<7; i++) detector.checkNexus();
        assertEquals(RECOVERING,detector.status().getFirst().state());
        assertEquals(2,detector.status().getFirst().recoveryChecks());
        assertEquals(java.util.List.of(opened),detector.incidents());
        detector.checkNexus();
        assertEquals(HEALTHY,detector.status().getFirst().state());
        assertNull(detector.status().getFirst().active());
        assertEquals(opened.id(),detector.incidents().getFirst().id());
        assertNotNull(detector.incidents().getFirst().resolved());
        assertEquals(1,metrics.get("chaosmind.incidents.opened").tag("target","nexus-health").counter().count());
    }

    @Test
    void localHttpFaultsAreClassifiedWithoutTouchingNexus() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var code = new AtomicInteger(200);
        server.createContext("/", exchange -> {
            try (exchange) {
                byte[] body = switch (exchange.getRequestURI().getPath()) {
                    case "/up" -> "{\"status\":\"UP\"}".getBytes();
                    case "/down" -> "{\"status\":\"DOWN\"}".getBytes();
                    default -> "broken".getBytes();
                };
                exchange.sendResponseHeaders(code.get(),body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        var probe = new Probe(HttpClient.newHttpClient(),new ObjectMapper());
        URI root = URI.create("http://127.0.0.1:"+server.getAddress().getPort());
        try {
            assertEquals(OK,probe.check(root.resolve("/up"),true));
            assertEquals(DOWN,probe.check(root.resolve("/down"),true));
            assertEquals(INVALID,probe.check(root,true));
            code.set(404);
            assertEquals(INVALID,probe.check(root,true));
            code.set(503);
            assertEquals(HTTP_ERROR,probe.check(root,true));
        } finally {
            server.stop(0);
        }
        assertEquals(UNREACHABLE,probe.check(root,true));
    }
}
