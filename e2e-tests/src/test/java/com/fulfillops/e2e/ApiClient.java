package com.fulfillops.e2e;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Calls the public API through the gateway as one signed-in user. */
final class ApiClient {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private final String baseUrl;
    private final String accessToken;

    private ApiClient(String baseUrl, String accessToken) {
        this.baseUrl = baseUrl;
        this.accessToken = accessToken;
    }

    record Result(int status, JsonNode body) {
    }

    static ApiClient signIn(String gatewayUrl, String email) {
        String baseUrl = gatewayUrl + "/api/v1";
        Result result = new ApiClient(baseUrl, null)
                .send("POST", "/auth/login", Map.of("email", email, "password", Platform.DEMO_PASSWORD), Map.of());
        return new ApiClient(baseUrl, result.body().required("accessToken").asText());
    }

    JsonNode get(String path) {
        Result result = send("GET", path, null, Map.of());
        if (result.status() != 200) {
            throw new IllegalStateException("GET " + path + " returned " + result.status() + ": " + result.body());
        }
        return result.body();
    }

    Result createOrder(String idempotencyKey, String productId, int quantity) {
        Map<String, Object> order = Map.of(
                "items", List.of(Map.of("productId", productId, "quantity", quantity)),
                "shippingAddress", Map.of("recipient", "Test Recipient", "addressLine", "1 Main Street", "city", "Austin",
                        "region", "Texas", "postalCode", "78701", "country", "US"));
        return send("POST", "/orders", order, Map.of("Idempotency-Key", idempotencyKey));
    }

    Result send(String method, String path, Object body, Map<String, String> headers) {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
            headers.forEach(request::header);
            if (accessToken != null) {
                request.header("Authorization", "Bearer " + accessToken);
            }
            HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Result(response.statusCode(), JSON.readTree(response.body()));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
