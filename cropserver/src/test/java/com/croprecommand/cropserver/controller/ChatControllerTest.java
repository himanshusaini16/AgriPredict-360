package com.croprecommand.cropserver.controller;

import com.croprecommand.cropserver.dto.ChatRequest;
import com.croprecommand.cropserver.dto.ChatResponse;
import com.croprecommand.cropserver.service.GeminiChatService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ChatControllerTest {

    @Test
    void returnsGenericServiceUnavailableMessageForProviderErrors() {
        GeminiChatService failingService = new GeminiChatService(null) {
            @Override
            public ChatResponse chat(ChatRequest request) {
                throw new RuntimeException("Gemini API error (404): private provider details");
            }
        };
        ChatController controller = new ChatController(failingService);

        var response = controller.chat(new ChatRequest("Hello", null, null));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals(
                "Sorry, our chat service is temporarily unavailable. Please try again shortly.",
                response.getBody().getReply()
        );
        assertFalse(response.getBody().getReply().contains("Gemini API error"));
    }
}
