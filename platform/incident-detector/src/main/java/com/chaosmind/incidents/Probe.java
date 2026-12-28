package com.chaosmind.incidents;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import static com.chaosmind.incidents.Monitor.Signal;

@Component
class Probe {
    private final HttpClient client;
    private final ObjectMapper mapper;

    Probe(HttpClient client, ObjectMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    Signal check(URI uri, boolean actuator) throws InterruptedException {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(2)).build();
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 500) return Signal.HTTP_ERROR;
            if (response.statusCode() != 200) return Signal.INVALID;
            if (!actuator) return response.body().contains("name=\"password\"") ? Signal.OK : Signal.INVALID;
            return switch (mapper.readTree(response.body()).path("status").asString("")) {
                case "UP" -> Signal.OK;
                case "DOWN", "OUT_OF_SERVICE" -> Signal.DOWN;
                default -> Signal.INVALID;
            };
        } catch (IOException unavailable) {
            return Signal.UNREACHABLE;
        } catch (JacksonException invalid) {
            return Signal.INVALID;
        }
    }
}
