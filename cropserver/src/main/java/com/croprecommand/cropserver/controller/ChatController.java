package com.croprecommand.cropserver.controller;

import com.croprecommand.cropserver.dto.ChatRequest;
import com.croprecommand.cropserver.dto.ChatResponse;
import com.croprecommand.cropserver.service.GeminiChatService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chat")
@CrossOrigin
public class ChatController {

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
            System.err.println("❌ Chat error: " + e.getMessage());
            String msg = e.getMessage() != null && (e.getMessage().contains("503") || e.getMessage().contains("timed out"))
                    ? "The AI service is currently experiencing high demand. Please try again in a few seconds."
                    : "Sorry, something went wrong while processing your request: " + e.getMessage();
            return ResponseEntity.internalServerError().body(
                    ChatResponse.builder()
                            .reply(msg)
                            .build()
            );
        }
    }
}
