package com.croprecommand.cropserver.controller;

import com.croprecommand.cropserver.dto.ChatRequest;
import com.croprecommand.cropserver.dto.ChatResponse;
import com.croprecommand.cropserver.service.GeminiChatService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chat")
@CrossOrigin
public class ChatController {

    private static final Logger LOGGER = LoggerFactory.getLogger(ChatController.class);
    private static final String TEMPORARY_ERROR_MESSAGE =
            "Sorry, our chat service is temporarily unavailable. Please try again shortly.";

    private final GeminiChatService geminiChatService;

    public ChatController(GeminiChatService geminiChatService) {
        this.geminiChatService = geminiChatService;
    }

    @PostMapping
    public ResponseEntity<ChatResponse> chat(@RequestBody ChatRequest request) {
        try {
            return ResponseEntity.ok(geminiChatService.chat(request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(
                    ChatResponse.builder().reply(e.getMessage()).build()
            );
        } catch (Exception e) {
            LOGGER.error("Chat request failed", e);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(
                    ChatResponse.builder()
                            .reply(TEMPORARY_ERROR_MESSAGE)
                            .build()
            );
        }
    }
}
