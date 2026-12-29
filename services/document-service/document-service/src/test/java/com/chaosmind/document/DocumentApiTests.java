package com.chaosmind.document;

import java.net.URI;
import java.net.http.*;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DocumentApiTests extends IntegrationEnvironment {
    private static final String RECOVERY = UUID.randomUUID().toString();

    @org.springframework.test.context.DynamicPropertySource
    static void recoveryKey(org.springframework.test.context.DynamicPropertyRegistry properties) {
        properties.add("CM_RECOVERY_KEY", () -> RECOVERY);
    }

    private HttpResponse<String> recover(UUID key, String credential, String body) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(url("/api/recovery/leave"))
                .header("Content-Type","application/json").header("X-Recovery-Key",credential)
                .header("Idempotency-Key",key.toString()).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void recoveryIsScopedAndRetrySafe() throws Exception {
        assertEquals(204,HttpClient.newHttpClient().send(HttpRequest.newBuilder(url("/api/recovery/ready"))
                .build(),HttpResponse.BodyHandlers.discarding()).statusCode());
        var key = UUID.randomUUID();
        var day = java.time.LocalDate.now().plusDays(95000);
        String body = """
                {"starts":"%s","ends":"%s","reason":"Fictional holiday"}
                """.formatted(day,day);
        assertEquals(401,recover(key,"invalid",body).statusCode());
        assertEquals(403,post("/api/recovery/leave","application/json",body).statusCode());
        var first = recover(key,RECOVERY,body);
        assertEquals(201,first.statusCode());
        UUID.fromString(first.body());
        assertEquals(first.body(),recover(key,RECOVERY,body).body());
        assertEquals(409,recover(key,RECOVERY,body.replace("holiday","event")).statusCode());
        assertEquals(409,recover(UUID.randomUUID(),RECOVERY,body).statusCode());
        assertEquals(400,recover(UUID.randomUUID(),RECOVERY,body.replace(day.toString(),"2000-01-01")).statusCode());
    }
    @LocalServerPort int port;
    private HttpClient client;
    private String csrf;

    private String token() throws Exception {
        return new tools.jackson.databind.ObjectMapper().readTree(get("/api/csrf").body()).get("token").asText();
    }

    @org.junit.jupiter.api.BeforeEach
    void login() throws Exception {
        loginAs("employee");
    }

    private void loginAs(String account) throws Exception {
        client = HttpClient.newBuilder().cookieHandler(new java.net.CookieManager()).build();
        csrf = token();
        var response = post("/api/login", "application/x-www-form-urlencoded",
                "username=" + account + "&password=" + passwordFor(account));
        assertEquals(204, response.statusCode());
        csrf = token();
    }

    private HttpResponse<String> post(String path, String type, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(url(path)).header("X-CSRF-TOKEN", csrf)
                .header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private URI url(String path) {
        String endpoint = path.startsWith("/api/") ? path : "/api/documents" + path;
        return URI.create("http://127.0.0.1:" + port + endpoint);
    }

    private HttpResponse<String> upload(String name) throws Exception {
        return upload("", name, "abc");
    }

    private HttpResponse<String> upload(String path, String name, String content) throws Exception {
        return upload(path, name, content, UUID.randomUUID());
    }

    private HttpResponse<String> upload(String path, String name, String content, UUID key) throws Exception {
        String part = "--xyz\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: text/plain\r\n\r\n" + content + "\r\n--xyz--\r\n";
        return client.send(HttpRequest.newBuilder(url(path)).timeout(java.time.Duration.ofSeconds(30))
                .header("Content-Type", "multipart/form-data; boundary=xyz")
                .header("X-CSRF-TOKEN", csrf).header("Idempotency-Key", key.toString())
                .POST(HttpRequest.BodyPublishers.ofString(part)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(url(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void requiresSessionAndCsrfToken() throws Exception {
        var anonymous = HttpClient.newHttpClient();
        var bucket = anonymous.send(HttpRequest.newBuilder(url("/api/health/storage")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, bucket.statusCode());
        assertEquals("{\"status\":\"UP\"}", bucket.body());
        assertEquals(401, anonymous.send(HttpRequest.newBuilder(url("")).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode());
        var unsafe = HttpRequest.newBuilder(url("/api/leave")).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        assertEquals(403, client.send(unsafe,HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(204, post("/api/logout","application/json","{}").statusCode());
        assertEquals(401, get("/api/me").statusCode());
    }

    @Test
    void duplicateRetriesAndPermissions() throws Exception {
        UUID key = UUID.randomUUID();
        var first = upload("", "private.txt", "one", key);
        assertEquals(201, first.statusCode(), first.body());
        assertEquals(first.body(), upload("", "private.txt", "one", key).body());
        assertEquals(409, upload("", "private.txt", "two", key).statusCode());
        String path = first.headers().firstValue("Location").orElseThrow().replace("/api/documents", "");
        UUID retry = UUID.randomUUID();
        String history = path + "/versions";
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CyclicBarrier(2);
            Callable<Integer> send = () -> {
                start.await(5, TimeUnit.SECONDS);
                return upload(history, "v2.txt", "two", retry).statusCode();
            };
            var a = pool.submit(send);
            var b = pool.submit(send);
            var codes = java.util.List.of(a.get(), b.get());
            assertTrue(codes.contains(201) && Set.of(201,409).containsAll(codes));
        }
        assertTrue(upload(history, "v2.txt", "two", retry).body().contains("\"version\":2"));
        assertEquals(404, get(history + "/3").statusCode());
        String shared = upload("?visibility=PUBLIC", "shared.txt", "shared").headers()
                .firstValue("Location").orElseThrow().replace("/api/documents", "");
        loginAs("manager");
        assertEquals(404, get(path).statusCode());
        assertEquals(404, get(history + "/1/download").statusCode());
        assertFalse(get("?q=private").body().contains(path.substring(1)));
        assertEquals("shared", get(shared + "/download").body());
        assertEquals(403, upload(shared + "/versions", "other.txt", "x").statusCode());
    }

    @Test
    void leaveDecisionsRequireManagerAndAreFinal() throws Exception {
        String leave = "/api/leave";
        String json = "application/json";
        var day = java.time.LocalDate.now().plusDays(java.util.concurrent.ThreadLocalRandom.current().nextInt(1000,90000));
        String body = "{\"starts\":\"" + day + "\",\"ends\":\"" + day + "\",\"reason\":\"Test leave\"}";
        var created = post(leave, json, body);
        assertEquals(201, created.statusCode(), created.body());
        assertEquals(409, post(leave, json, body).statusCode());
        String decision = leave + "/" + created.body().replace("\"", "") + "/decision";
        String approval = "{\"outcome\":\"APPROVED\"}";
        assertEquals(403, post(decision, json, approval).statusCode());
        loginAs("manager");
        assertEquals(204, post(decision, json, approval).statusCode());
        assertEquals(409, post(decision, json, approval).statusCode());
        assertEquals(403, post(leave, json, body).statusCode());
    }

    @Test
    void roundTrip() throws Exception {
        var created = upload("policy.txt");
        assertEquals(201, created.statusCode(), created.body());
        String path = "/" + UUID.fromString(created.headers().firstValue("Location").orElseThrow()
                .replace("/api/documents/", ""));
        assertTrue(created.body().contains("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
        assertFalse(created.body().contains("objectKey"));
        assertTrue(get("").body().contains(path.substring(1)));
        assertEquals("abc", get(path + "/download").body());
        assertTrue(get(path).body().contains("\"accessCount\":1"));
    }

    @Test
    void simultaneousUploadsKeepBothVersionsAndOriginal() throws Exception {
        String path = upload("original.txt").headers().firstValue("Location").orElseThrow()
                .replace("/api/documents", "");
        String history = path + "/versions";
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var results = new java.util.ArrayList<Future<String>>();
            for (String content : Set.of("alpha", "beta")) {
                results.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    var response = upload(history, content + ".txt", content);
                    assertEquals(201, response.statusCode(), response.body());
                    String location = response.headers().firstValue("Location").orElseThrow()
                            .replace("/api/documents", "");
                    assertTrue(get(location).body().contains(content + ".txt"));
                    assertEquals(content, get(location + "/download").body());
                    return location;
                }));
            }
            assertEquals(Set.of(history + "/2", history + "/3"),
                    Set.of(results.get(0).get(), results.get(1).get()));
        }
        var items = new tools.jackson.databind.ObjectMapper().readTree(get(history).body());
        assertEquals(3, items.size());
        for (int i = 0; i < 3; i++) assertEquals(3 - i, items.get(i).get("version").asInt());
        assertEquals("abc", get(history + "/1/download").body());
        assertEquals(get(history + "/3/download").body(), get(path + "/download").body());
        assertTrue(get(path).body().contains("\"version\":3"));
        assertTrue(get(path).body().contains("\"accessCount\":5"));
        assertEquals("[]", get(history + "?page=1").body());
        assertEquals(404, get(history + "/4/download").statusCode());
        assertEquals(400, get(history + "/0").statusCode());
    }

    @Test
    void rejectsBadRequests() throws Exception {
        String missing = "/" + UUID.randomUUID() + "/versions";
        assertEquals(404, upload(missing, "missing.txt", "abc").statusCode());
        assertEquals(404, get(missing).statusCode());
        assertEquals(400, upload("../invalid.txt").statusCode());
        assertEquals(400, get("?page=-1").statusCode());
        assertEquals(404, get("/" + UUID.randomUUID()).statusCode());
    }
}
