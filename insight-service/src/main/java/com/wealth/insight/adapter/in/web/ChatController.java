package com.wealth.insight.adapter.in.web;

import com.wealth.insight.application.port.in.AnswerChat;
import com.wealth.insight.application.port.in.ChatRequest;
import com.wealth.insight.application.port.in.ChatResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Stateless conversational REST endpoint for market insight queries.
 *
 * <p>Delegates entirely to {@code ChatResolutionService} which owns the full resolution turn:
 * catalog-validated explicit ticker, deterministic preflight normalization, discovery shortcut,
 * LLM asset resolution, catalog validation of LLM proposals, intent branching, and response
 * building (Task 10 / Req 1.1, 6.5, 11.2).
 *
 * <p>The legacy regex {@code resolveTicker} pipeline has been removed and superseded by the
 * LLM-driven orchestration in {@code ChatResolutionService}.
 */
@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private static final int MAX_MESSAGE_LENGTH = 500;

    private final AnswerChat answerChat;

    public ChatController(AnswerChat answerChat) {
        this.answerChat = answerChat;
    }

    /**
     * Handles a single conversational turn. Preserves the existing endpoint contract
     * ({@code POST /api/chat}, {@link ChatRequest} / {@link ChatResponse}).
     */
    @PostMapping
    public ResponseEntity<?> chat(@RequestBody ChatRequest request) {
        if (request.message() != null && request.message().length() > MAX_MESSAGE_LENGTH) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Message must be at most " + MAX_MESSAGE_LENGTH + " characters"));
        }
        return ResponseEntity.ok(answerChat.handle(request));
    }
}
