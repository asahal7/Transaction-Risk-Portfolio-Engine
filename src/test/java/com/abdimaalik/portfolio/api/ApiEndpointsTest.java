package com.abdimaalik.portfolio.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.http.HttpRequest;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiEndpointsTest extends ApiIntegrationTest {

    // ---- Assets ----

    @Test
    void addsAndReturnsAssets() {
        Response created = postAsset("""
                {"name": "Stock A", "value": 1000.5, "risk": 0.2}""");
        assertEquals(201, created.status());
        assertTrue(created.raw().headers().firstValue("Location").orElseThrow().endsWith("/api/assets/Stock%20A"));
        addAsset("BTC", "0", "1");

        Response one = get("/api/assets/Stock%20A");
        assertEquals(200, one.status());
        assertEquals(created.body(), one.body());
        assertTrue(one.body().contains("\"value\":1000.5000"), one.body());
        assertEquals(0.2, one.<Double>read("$.risk"));
        assertEquals(List.of("BTC", "Stock A"), get("/api/assets").read("$[*].name"));
    }

    @Test
    void unknownAssetIsNotFound() {
        get("/api/assets/GHOST").assertProblem(404, "ASSET_NOT_FOUND");
    }

    @Test
    void duplicateAssetIsAConflict() {
        addAsset("AAPL", "1000", "0.2");

        postAsset("""
                {"name": "AAPL", "value": 5, "risk": 0.1}""").assertProblem(409, "ASSET_ALREADY_EXISTS");
        assertMoney("1000", valueOf("AAPL"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "name  | {'value': 1, 'risk': 0}",
            "name  | {'name': '  ', 'value': 1, 'risk': 0}",
            "name  | {'name': 'a\\u0000b', 'value': 1, 'risk': 0}",
            "name  | {'name': 'a/b', 'value': 1, 'risk': 0}",
            "value | {'name': 'A', 'risk': 0}",
            "value | {'name': 'A', 'value': -0.0001, 'risk': 0}",
            "value | {'name': 'A', 'value': 0.00001, 'risk': 0}",
            "value | {'name': 'A', 'value': 1e15, 'risk': 0}",
            "risk  | {'name': 'A', 'value': 1}",
            "risk  | {'name': 'A', 'value': 1, 'risk': -0.1}",
            "risk  | {'name': 'A', 'value': 1, 'risk': 1.1}",
            "risk  | {'name': 'A', 'value': 1, 'risk': 'NaN'}"
    }, quoteCharacter = '"')
    void invalidAssetNamesTheField(String field, String json) {
        Response response = postAsset(json.replace('\'', '"')).assertProblem(400, "VALIDATION_FAILED");

        List<String> fields = response.read("$.errors[*].field"); // NaN breaks two rules of the same field
        assertEquals(Set.of(field), Set.copyOf(fields), response.body());
        assertEquals(0, countRows("assets"));
    }

    // ---- Transactions ----

    @Test
    void buysAndSells() {
        addAsset("AAPL", "1000", "0.2");

        Response buy = trade("k1", "BUY", "AAPL", "0.25");
        Response sell = trade("k2", "SELL", "AAPL", "1000.25");

        assertEquals(201, buy.status());
        assertEquals("k1", buy.read("$.idempotencyKey"));
        assertEquals("BUY", buy.read("$.type"));
        assertTrue(buy.body().contains("\"valueBefore\":1000.0000,\"valueAfter\":1000.2500"), buy.body());
        assertEquals(201, sell.status());
        assertMoney("0", valueOf("AAPL"));
    }

    @Test
    void retryReturnsTheOriginalResponse() {
        addAsset("AAPL", "1000", "0.2");

        Response first = trade("k1", "BUY", "AAPL", "500");
        Response retry = trade("k1", "BUY", "AAPL", "500.00");

        assertEquals(first.status(), retry.status());
        assertEquals(first.body(), retry.body());
        assertTrue(first.raw().headers().firstValue("Idempotency-Replayed").isEmpty());
        assertEquals("true", retry.raw().headers().firstValue("Idempotency-Replayed").orElseThrow());
        assertMoney("1500", valueOf("AAPL"));
    }

    @Test
    void retryOfARejectionReturnsTheSameRejection() {
        addAsset("AAPL", "100", "0.2");

        Response first = trade("k1", "SELL", "AAPL", "101").assertProblem(422, "INSUFFICIENT_ASSET_VALUE");
        trade("k2", "BUY", "AAPL", "500");
        Response retry = trade("k1", "SELL", "AAPL", "101");

        assertEquals(first.body(), retry.body());
        assertEquals("true", retry.raw().headers().firstValue("Idempotency-Replayed").orElseThrow());
    }

    @Test
    void reusingAKeyForADifferentRequestIsAConflict() {
        addAsset("AAPL", "1000", "0.2");
        trade("k1", "BUY", "AAPL", "500");

        trade("k1", "BUY", "AAPL", "501").assertProblem(409, "IDEMPOTENCY_KEY_CONFLICT");
        assertMoney("1500", valueOf("AAPL"));
    }

    @Test
    void tradesThatBreakABusinessRuleAreUnprocessable() {
        addAsset("AAPL", "999999999999999.9999", "0.2");

        trade("k1", "BUY", "GHOST", "1").assertProblem(422, "UNKNOWN_ASSET");
        trade("k2", "BUY", "AAPL", "0.0001").assertProblem(422, "VALUE_LIMIT_EXCEEDED");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "type      | {'assetName': 'AAPL', 'amount': 1}",
            "assetName | {'type': 'BUY', 'amount': 1}",
            "amount    | {'type': 'BUY', 'assetName': 'AAPL'}",
            "amount    | {'type': 'BUY', 'assetName': 'AAPL', 'amount': null}",
            "amount    | {'type': 'BUY', 'assetName': 'AAPL', 'amount': 0}",
            "amount    | {'type': 'BUY', 'assetName': 'AAPL', 'amount': -5}",
            "amount    | {'type': 'BUY', 'assetName': 'AAPL', 'amount': 0.00001}",
            "amount    | {'type': 'BUY', 'assetName': 'AAPL', 'amount': 1e999999}"
    }, quoteCharacter = '"')
    void invalidTransactionNamesTheField(String field, String json) {
        addAsset("AAPL", "1000", "0.2");

        Response response = postTransaction("k1", json.replace('\'', '"')).assertProblem(400, "VALIDATION_FAILED");

        assertEquals(List.of(field), response.read("$.errors[*].field"), response.body());
        // The key is still free for a corrected request.
        assertEquals(201, trade("k1", "BUY", "AAPL", "1").status());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{'type': 'BUY', 'assetName': 'AAPL', 'amount': NaN}",
            "{'type': 'BUY', 'assetName': 'AAPL', 'amount': 'NaN'}",
            "{'type': 'BUY', 'assetName': 'AAPL', 'amount': Infinity}",
            "{'type': 'BUY', 'assetName': 'AAPL', 'amount': 'Infinity'}",
            "{'type': 'GIFT', 'assetName': 'AAPL', 'amount': 1}",
            "{'type': 'BUY', 'assetName': 'AAPL', 'amount': 1, 'extra': true}",
            "{'type': ",
            ""
    })
    void unreadableBodyIsABadRequest(String json) {
        postTransaction("k1", json.replace('\'', '"')).assertProblem(400, "BAD_REQUEST");
    }

    @Test
    void idempotencyKeyIsRequiredAndChecked() {
        String body = """
                {"type": "BUY", "assetName": "AAPL", "amount": 1}""";

        send(request("/api/transactions").POST(HttpRequest.BodyPublishers.ofString(body)))
                .assertProblem(400, "BAD_REQUEST");
        for (String key : List.of("", "has space", "k".repeat(256))) {
            Response response = postTransaction(key, body).assertProblem(400, "VALIDATION_FAILED");
            assertEquals(List.of("idempotencyKey"), response.read("$.errors[*].field"));
        }
    }

    // ---- Portfolio and audit log ----

    @Test
    void summarisesValueAndRisk() {
        Response empty = get("/api/portfolio");
        assertEquals(200, empty.status());
        assertEquals(0, empty.<Integer>read("$.assetCount"));

        addAsset("Stock", "3000", "0.2");
        addAsset("Crypto", "1000", "0.8");

        Response summary = get("/api/portfolio");
        assertTrue(summary.body().contains("\"totalValue\":4000.0000"), summary.body());
        assertEquals(0.35, summary.<Number>read("$.risk").doubleValue(), 1e-9);
        assertEquals(2, summary.<Integer>read("$.assetCount"));
    }

    @Test
    void pagesThroughTheAuditLog() {
        addAsset("AAPL", "1000", "0.2");
        for (int i = 0; i < 3; i++) {
            trade("k" + i, "BUY", "AAPL", "1");
        }

        Response page = get("/api/audit-log?page=1&size=2");

        assertEquals(200, page.status());
        assertEquals(List.of("k2"), page.read("$.items[*].idempotencyKey"));
        assertEquals(3, page.<Integer>read("$.totalItems"));
        assertEquals(20, get("/api/audit-log").<Integer>read("$.size"));
    }

    @ParameterizedTest
    @CsvSource({"page=-1, VALIDATION_FAILED", "size=0, VALIDATION_FAILED", "size=101, VALIDATION_FAILED",
            "page=abc, BAD_REQUEST"})
    void invalidPageIsABadRequest(String query, String code) {
        get("/api/audit-log?" + query).assertProblem(400, code);
    }

    // ---- Errors raised by the framework use the same format ----

    @Test
    void frameworkErrorsUseTheSameFormat() {
        get("/api/nothing").assertProblem(404, "NOT_FOUND");
        send(request("/api/portfolio").DELETE()).assertProblem(405, "METHOD_NOT_ALLOWED");
        send(request("/api/assets").setHeader("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("x"))).assertProblem(415, "UNSUPPORTED_MEDIA_TYPE");
    }
}
