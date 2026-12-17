package com.croprecommand.cropserver.service;

import com.croprecommand.cropserver.dto.ChatRequest;
import com.croprecommand.cropserver.dto.ChatResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GeminiChatServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void fallsBackWhenConfiguredModelIsUnavailable() throws Exception {
        AtomicInteger callCount = new AtomicInteger();
        List<String> requestedModels = new ArrayList<>();
        HttpServer server = startServer(exchange -> {
            JsonNode payload = objectMapper.readTree(exchange.getRequestBody());
            requestedModels.add(payload.path("model").asText());
            if (callCount.getAndIncrement() == 0) {
                respond(exchange, 404, "{\"error\":\"model not found\"}");
            } else {
                respond(exchange, 200, successfulResponse());
            }
        });

        try {
            GeminiChatService service = createService(server, "primary-model", "fallback-model");

            ChatResponse response = service.chat(new ChatRequest("Hello", null, null));

            assertEquals("Hello from fallback", response.getReply());
            assertEquals(List.of("primary-model", "fallback-model"), requestedModels);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void makesAtMostThreeAttemptsForRetryableFailures() throws Exception {
        AtomicInteger callCount = new AtomicInteger();
        HttpServer server = startServer(exchange -> {
            callCount.incrementAndGet();
            respond(exchange, 503, "{\"error\":\"provider unavailable\"}");
        });

        try {
            GeminiChatService service = createService(server, "only-model", "");

            assertThrows(RuntimeException.class, () -> service.chat(new ChatRequest("Hello", null, null)));

            assertEquals(3, callCount.get());
        } finally {
            server.stop(0);
        }
    }

    private GeminiChatService createService(HttpServer server, String model, String fallbackModels) {
        GeminiChatService service = new GeminiChatService(null);
        ReflectionTestUtils.setField(service, "apiKey", "test-key");
        ReflectionTestUtils.setField(service, "model", model);
        ReflectionTestUtils.setField(service, "fallbackModels", fallbackModels);
        ReflectionTestUtils.setField(service, "apiUrl",
                "http://127.0.0.1:" + server.getAddress().getPort() + "/interactions");
        return service;
    }

    private HttpServer startServer(com.sun.net.httpserver.HttpHandler handler) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/interactions", handler);
        server.start();
        return server;
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws java.io.IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, response.length);
        try (var responseBody = exchange.getResponseBody()) {
            responseBody.write(response);
        }
    }

    private String successfulResponse() {
        return """
                {"id":"interaction-1","steps":[{"type":"model_output","content":[{"type":"text","text":"Hello from fallback"}]}]}
                """;
    }
}
