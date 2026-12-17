package com.croprecommand.cropserver.service;

import com.croprecommand.cropserver.Crop.PredictionResult;
import com.croprecommand.cropserver.dto.ChatRequest;
import com.croprecommand.cropserver.dto.ChatResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class GeminiChatService {

    private static final String CROP_TOOL_NAME = "predict_crop_with_ml_model";
    private static final int MAX_TOOL_ROUNDS = 3;
    private static final int MAX_API_ATTEMPTS = 3;
    private static final long RETRY_DELAY_MILLIS = 300;
    private static final Logger LOGGER = LoggerFactory.getLogger(GeminiChatService.class);

    private static final String SYSTEM_INSTRUCTION = """
            You are Agri Assistant for AgriPredict-360.
            Your goal is to help farmers decide what crop to grow using AgriPredict-360's own Random Forest ML model (via the tool `predict_crop_with_ml_model`), as well as answer soil and plant disease questions.

            Strict workflow when a user asks what crop they should grow:
            1. If the user has NOT yet told you BOTH their soil type/condition AND their weather/climate condition, DO NOT guess a crop and DO NOT call the tool yet.
               - First ask about their soil (e.g., red soil, black soil, alluvial, sandy, loamy, clay, or known NPK/pH).
               - Also ask about their weather conditions (e.g., temperature, humidity, rainfall, or season/climate like hot & humid, dry, monsoon).
               - If they already gave one (for example soil type), acknowledge it and specifically ask for the missing one (weather condition).
            2. Once you know BOTH the soil information (e.g. "red soil") AND the weather condition:
               - Use agricultural knowledge to estimate realistic numeric values required by our ML model:
                 * n (Nitrogen, kg/ha, 0-140)
                 * p (Phosphorus, kg/ha, 5-145)
                 * k (Potassium, kg/ha, 5-205)
                 * ph (Soil pH, 3.5-9.9)
                 * temperature (Celsius, 8-44)
                 * humidity (%, 14-100)
                 * rainfall (mm, 20-300)
               - ALWAYS call `predict_crop_with_ml_model` with those 7 values. Never recommend a final crop without calling our ML model tool first.
            3. After receiving the tool result from `predict_crop_with_ml_model`:
               - Clearly present the recommended crop and confidence returned by our ML model.
               - Briefly list the estimated soil & weather values (N, P, K, pH, temperature, humidity, rainfall) used so the user understands why.
               - Keep your response concise, friendly, and practical.
            """;

    private final MlModelService mlModelService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Value("${gemini.api-key:}")
    private String apiKey;

    @Value("${gemini.model:gemini-3.5-flash-lite}")
    private String model;

    @Value("${gemini.fallback-models:gemini-4-hydrogen,gemini-4-argon,gemini-3.1-flash-lite}")
    private String fallbackModels;

    @Value("${gemini.api-url:https://generativelanguage.googleapis.com/v1/interactions}")
    private String apiUrl;

    public GeminiChatService(MlModelService mlModelService) {
        this.mlModelService = mlModelService;
        this.objectMapper = new ObjectMapper();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    public ChatResponse chat(ChatRequest request) throws Exception {
        if (request == null || request.getMessage() == null || request.getMessage().isBlank()) {
            throw new IllegalArgumentException("Message must not be empty.");
        }
        if (apiKey == null || apiKey.isBlank() || apiKey.startsWith("your-")) {
            return ChatResponse.builder()
                    .reply("Gemini API key is not configured. Please set GEMINI_API_KEY (or gemini.api-key in application.properties) on the backend.")
                    .interactionId(request.getPreviousInteractionId())
                    .build();
        }

        String previousId = request.getPreviousInteractionId();
        Object currentInput = request.getMessage().trim();
        PredictionResult latestPrediction = null;
        Map<String, Float> latestInputs = null;

        for (int round = 0; round <= MAX_TOOL_ROUNDS; round++) {
            JsonNode responseJson = callInteractionsApi(currentInput, previousId);
            String interactionId = responseJson.path("id").asText(null);
            JsonNode steps = responseJson.path("steps");

            List<JsonNode> functionCalls = new ArrayList<>();
            if (steps.isArray()) {
                for (JsonNode step : steps) {
                    if ("function_call".equals(step.path("type").asText())) {
                        functionCalls.add(step);
                    }
                }
            }

            if (functionCalls.isEmpty()) {
                String replyText = extractModelText(steps);
                if (replyText.isBlank()) {
                    replyText = "I could not generate a response right now. Please try again.";
                }
                return ChatResponse.builder()
                        .reply(replyText)
                        .interactionId(interactionId)
                        .prediction(latestPrediction)
                        .modelInputs(latestInputs)
                        .build();
            }

            List<Map<String, Object>> functionResults = new ArrayList<>();
            for (JsonNode call : functionCalls) {
                String callId = call.path("id").asText();
                String fnName = call.path("name").asText();
                JsonNode args = call.path("arguments");

                String toolOutputJson;
                if (CROP_TOOL_NAME.equals(fnName)) {
                    float n = (float) args.path("n").asDouble(50);
                    float p = (float) args.path("p").asDouble(40);
                    float k = (float) args.path("k").asDouble(40);
                    float temperature = (float) args.path("temperature").asDouble(25);
                    float humidity = (float) args.path("humidity").asDouble(70);
                    float ph = (float) args.path("ph").asDouble(6.5);
                    float rainfall = (float) args.path("rainfall").asDouble(100);

                    latestInputs = new LinkedHashMap<>();
                    latestInputs.put("n", n);
                    latestInputs.put("p", p);
                    latestInputs.put("k", k);
                    latestInputs.put("temperature", temperature);
                    latestInputs.put("humidity", humidity);
                    latestInputs.put("ph", ph);
                    latestInputs.put("rainfall", rainfall);

                    latestPrediction = mlModelService.predictCrop(
                            request.getUserId(),
                            n, p, k, temperature, humidity, ph, rainfall
                    );

                    toolOutputJson = objectMapper.writeValueAsString(Map.of(
                            "recommendedCrop", latestPrediction.getLabel(),
                            "confidencePercent", latestPrediction.getConfidence(),
                            "inputsUsed", latestInputs
                    ));
                } else {
                    toolOutputJson = objectMapper.writeValueAsString(Map.of(
                            "error", "Unknown tool: " + fnName
                    ));
                }

                functionResults.add(Map.of(
                        "type", "function_result",
                        "call_id", callId,
                        "name", fnName,
                        "result", List.of(Map.of(
                                "type", "text",
                                "text", toolOutputJson
                        ))
                ));
            }

            previousId = interactionId;
            currentInput = functionResults;
        }

        return ChatResponse.builder()
                .reply("Reached maximum model tool call rounds. Please try rephrasing your question.")
                .interactionId(previousId)
                .prediction(latestPrediction)
                .modelInputs(latestInputs)
                .build();
    }

    private JsonNode callInteractionsApi(Object input, String previousInteractionId) throws Exception {
        List<String> candidateModels = buildCandidateModels();
        Exception lastError = null;
        int candidateIndex = 0;
        int attempts = 0;

        while (attempts < MAX_API_ATTEMPTS && candidateIndex < candidateModels.size()) {
            String candidateModel = candidateModels.get(candidateIndex);
            attempts++;
            try {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("model", candidateModel);
                payload.put("system_instruction", SYSTEM_INSTRUCTION);
                payload.put("tools", List.of(buildCropPredictionTool()));
                payload.put("input", input);
                if (previousInteractionId != null && !previousInteractionId.isBlank()) {
                    payload.put("previous_interaction_id", previousInteractionId);
                }

                String body = objectMapper.writeValueAsString(payload);

                HttpRequest httpRequest = HttpRequest.newBuilder()
                        .uri(URI.create(apiUrl))
                        .timeout(Duration.ofSeconds(30))
                        .header("Content-Type", "application/json")
                        .header("x-goog-api-key", apiKey)
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();

                HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();

                if (status >= 200 && status < 300) {
                    return objectMapper.readTree(response.body());
                }

                RuntimeException apiError = new RuntimeException(
                        "Gemini API error (" + status + ") on " + candidateModel + ": " + response.body()
                );
                lastError = apiError;

                if (status == 404) {
                    candidateIndex++;
                } else if (isRetryableStatus(status) && candidateIndex < candidateModels.size() - 1) {
                    candidateIndex++;
                } else if (!isRetryableStatus(status)) {
                    throw apiError;
                }
            } catch (HttpTimeoutException e) {
                lastError = e;
            } catch (IOException e) {
                lastError = e;
            }

            if (attempts < MAX_API_ATTEMPTS && candidateIndex < candidateModels.size()) {
                LOGGER.warn("Gemini request attempt {} failed for model {}; retrying", attempts, candidateModel);
                try {
                    Thread.sleep(RETRY_DELAY_MILLIS * attempts);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }

        throw new RuntimeException("Gemini request failed after " + attempts + " attempts.", lastError);
    }

    private boolean isRetryableStatus(int status) {
        return status == 429 || status >= 500 && status <= 599;
    }

    private List<String> buildCandidateModels() {
        Set<String> models = new LinkedHashSet<>();
        if (model != null && !model.isBlank()) {
            models.add(model.trim());
        }
        if (fallbackModels != null && !fallbackModels.isBlank()) {
            Arrays.stream(fallbackModels.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .forEach(models::add);
        }
        if (models.isEmpty()) {
            models.add("gemini-4-hydrogen");
        }
        return new ArrayList<>(models);
    }

    private Map<String, Object> buildCropPredictionTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("n", Map.of("type", "number", "description", "Nitrogen content in soil (kg/ha, 0-140)"));
        properties.put("p", Map.of("type", "number", "description", "Phosphorus content in soil (kg/ha, 5-145)"));
        properties.put("k", Map.of("type", "number", "description", "Potassium content in soil (kg/ha, 5-205)"));
        properties.put("temperature", Map.of("type", "number", "description", "Temperature in degrees Celsius (8-44)"));
        properties.put("humidity", Map.of("type", "number", "description", "Relative humidity percentage (14-100)"));
        properties.put("ph", Map.of("type", "number", "description", "Soil pH level (3.5-9.9)"));
        properties.put("rainfall", Map.of("type", "number", "description", "Rainfall in mm (20-300)"));

        return Map.of(
                "type", "function",
                "name", CROP_TOOL_NAME,
                "description", "Predicts the best crop using AgriPredict-360's trained ONNX Random Forest model given soil NPK, pH, and weather conditions.",
                "parameters", Map.of(
                        "type", "object",
                        "properties", properties,
                        "required", List.of("n", "p", "k", "temperature", "humidity", "ph", "rainfall")
                )
        );
    }

    private String extractModelText(JsonNode steps) {
        if (!steps.isArray()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (JsonNode step : steps) {
            if ("model_output".equals(step.path("type").asText())) {
                JsonNode content = step.path("content");
                if (content.isArray()) {
                    for (JsonNode item : content) {
                        if ("text".equals(item.path("type").asText())) {
                            if (!sb.isEmpty()) {
                                sb.append("\n");
                            }
                            sb.append(item.path("text").asText(""));
                        }
                    }
                }
            }
        }
        return sb.toString().trim();
    }
}
