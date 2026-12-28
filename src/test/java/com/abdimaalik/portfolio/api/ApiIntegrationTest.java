package com.abdimaalik.portfolio.api;

import com.abdimaalik.portfolio.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Sends real HTTP requests to the running application. */
abstract class ApiIntegrationTest extends IntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    record Response(int status, String body, HttpResponse<String> raw) {

        <T> T read(String path) {
            return JsonPath.read(body, path);
        }

        /** Checks the format shared by every error. */
        Response assertProblem(int expectedStatus, String expectedCode) {
            assertEquals(expectedStatus, status, body);
            assertEquals("application/problem+json", raw.headers().firstValue("Content-Type").orElse(null));
            assertEquals(expectedCode, read("$.code"));
            assertEquals(expectedStatus, this.<Integer>read("$.status"));
            assertEquals(false, this.<String>read("$.detail").isBlank());
            return this;
        }
    }

    Response get(String path) {
        return send(request(path).GET());
    }

    Response postAsset(String json) {
        return send(request("/api/assets").POST(HttpRequest.BodyPublishers.ofString(json)));
    }

    Response postTransaction(String key, String json) {
        return send(request("/api/transactions").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(json)));
    }

    Response trade(String key, String type, String asset, String amount) {
        return postTransaction(key, """
                {"type": "%s", "assetName": "%s", "amount": %s}""".formatted(type, asset, amount));
    }

    void addAsset(String name, String value, String risk) {
        assertEquals(201, postAsset("""
                {"name": "%s", "value": %s, "risk": %s}""".formatted(name, value, risk)).status());
    }

    HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json");
    }

    Response send(HttpRequest.Builder request) {
        try {
            HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body(), response);
        } catch (Exception e) {
            throw new AssertionError("request failed", e);
        }
    }
}
