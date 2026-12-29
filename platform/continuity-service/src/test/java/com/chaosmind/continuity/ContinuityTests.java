package com.chaosmind.continuity;

import java.net.URI;
import java.net.http.*;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:25432/continuity?currentSchema=continuity_tests",
    "spring.flyway.schemas=continuity_tests", "spring.flyway.default-schema=continuity_tests",
    "sync.initial=PT1H"
})
class ContinuityTests {
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate transactions;
    @Autowired BackupController controller;
    @LocalServerPort int port;

    private final UUID id = UUID.randomUUID();
    private final Instant now = Instant.now();
    private Source.Entry entry(String visibility, long reads, int revision) {
        return new Source.Entry(id,revision,"rules.txt","employee","text/plain",now,
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",3,
                UUID.randomUUID().toString(),reads,visibility,false,0);
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="CM_TEST_ANSWERS", matches="true")
    void localAnswerThroughAuthenticatedApi() throws Exception {
        var source = mock(Source.class);
        byte[] bytes = "Employees receive 18 days of annual leave.".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var policy = new Source.Entry(id,3,"leave.txt","employee","text/plain",now,
                HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)),
                bytes.length,UUID.randomUUID().toString(),1,"PUBLIC",false,0);
        when(source.catalog()).thenReturn(List.of(policy),List.of());
        when(source.read(policy)).thenReturn(bytes);
        var worker = new Synchronizer(source,db,transactions);
        worker.synchronize();
        String path = "/questions?q=How+many+days+of+annual+leave+do+employees+receive%3F";
        var response = get(path,true);
        assertEquals(200,response.statusCode());
        assertTrue(response.body().contains("\"status\":\"supported\""),response.body());
        assertTrue(response.body().contains("\"text\":\"Employees receive 18 days of annual leave.\""));
        assertEquals(200,download(3,true).statusCode());
        worker.synchronize();
        assertFalse(get(path,true).body().contains("18 days"));
        assertEquals(404,download(3,true).statusCode());
    }

    @Test
    void eligibilityBeforeRanking() {
        var popular = entry("PUBLIC",50,1);
        var candidates = List.of(entry("PRIVATE",10000,1),entry("PUBLIC",0,1),popular);
        assertEquals(List.of(popular),Selection.choose(candidates,now,3));
        assertTrue(Selection.choose(candidates,now,2).isEmpty());
    }

    @Test
    void outageExpiryAndRevocation() throws Exception {
        var source = mock(Source.class);
        var worker = new Synchronizer(source,db,transactions);
        var original = entry("PUBLIC",1,1);
        when(source.catalog()).thenReturn(List.of(original));
        when(source.read(original)).thenReturn("abc".getBytes());
        worker.synchronize();
        worker.synchronize();
        verify(source,times(1)).read(original);
        assertEquals(1,controller.search("RULE").documents().size());
        assertTrue(controller.search("unknown").documents().isEmpty());

        // A separate client with no reachable primary tests the HTTP read path during outage.
        try (var disconnected = new Source("jdbc:postgresql://127.0.0.1:1/unreachable?connectTimeout=1",
                "unused", URI.create("http://127.0.0.1:1"),"unused")) {
            new Synchronizer(disconnected,db,transactions).synchronize();
            assertEquals("SOURCE_UNAVAILABLE",controller.search("").status());
            assertEquals(401, download(1,false).statusCode());
            assertEquals(401, get("/passages?q=abc",false).statusCode());
            assertEquals(401, get("/questions?q=abc",false).statusCode());
            assertEquals(400, get("/questions?q=%20",true).statusCode());
            assertTrue(get("/questions?q=abc",true).body().contains("\"quote\":\"abc\""));
            assertEquals(400, get("/passages?q=%20",true).statusCode());
            var passages = get("/passages?q=ABC",true);
            assertEquals(200, passages.statusCode());
            assertTrue(passages.body().contains("\"quote\":\"abc\""));
            assertEquals(List.of(new BackupController.Passage(id,1,"rules.txt","abc",1)),
                    controller.passages("ABC").documents());
            assertTrue(controller.passages(".*").documents().isEmpty());
            var result = download(1,true);
            assertEquals(200,result.statusCode());
            assertEquals("abc",result.body());
            assertEquals(404,download(2,true).statusCode());
        }
        db.update("update sync_state set checked_at=now()-interval '25 hours'");
        assertTrue(controller.search("").expired());
        assertTrue(controller.questions("abc").snapshot().documents().isEmpty());
        assertTrue(controller.passages("abc").documents().isEmpty());
        assertEquals(404,download(1,true).statusCode());
        worker.synchronize();
        when(source.catalog()).thenReturn(List.of(entry("PRIVATE",100,1)));
        worker.synchronize();
        assertTrue(controller.questions("abc").snapshot().documents().isEmpty());
        assertTrue(controller.passages("abc").documents().isEmpty());
        assertEquals(404,download(1,true).statusCode());
    }

    @Test
    void revisionReplacementAndIntegrity() throws Exception {
        var source = mock(Source.class);
        var worker = new Synchronizer(source,db,transactions);
        var one = entry("PUBLIC",1,1);
        var two = entry("PUBLIC",1,2);
        when(source.catalog()).thenReturn(List.of(one),List.of(two),List.of(two),List.of());
        when(source.read(one)).thenReturn("abc".getBytes());
        when(source.read(two)).thenReturn("bad".getBytes(),"abc".getBytes());
        worker.synchronize();
        worker.synchronize();
        assertEquals("PARTIAL",controller.search("").status());
        assertTrue(controller.search("").documents().isEmpty());
        worker.synchronize();
        assertEquals(200,download(2,true).statusCode());
        assertEquals(2,controller.passages("abc").documents().getFirst().revision());
        db.update("update copies set content_type='application/pdf' where id=?", id);
        assertTrue(controller.passages("abc").documents().isEmpty());
        db.update("update copies set content_type='text/plain' where id=?", id);
        db.update("update copies set body=? where id=?", "bad".getBytes(), id);
        assertTrue(controller.passages("bad").documents().isEmpty());
        assertTrue(controller.questions("bad").snapshot().documents().isEmpty());
        assertEquals(502,download(2,true).statusCode());
        worker.synchronize();
        assertTrue(controller.search("").documents().isEmpty());
    }

    private HttpResponse<String> download(int revision, boolean authorized) throws Exception {
        return get("/"+id+"/"+revision+"/download", authorized);
    }

    private HttpResponse<String> get(String path, boolean authorized) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/backup"+path))
                .header("Accept","application/json");
        if (authorized) {
            String credentials = "employee:"+System.getenv("CM_EMPLOYEE_PASSWORD");
            request.header("Authorization","Basic "+Base64.getEncoder().encodeToString(credentials.getBytes()));
        }
        return HttpClient.newHttpClient().send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
}
