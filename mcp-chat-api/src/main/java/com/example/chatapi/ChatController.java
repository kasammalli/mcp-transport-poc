package com.example.chatapi;

import java.util.Arrays;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    /** Chat over one transport: {"message": "...", "transport": "sse|streamable", "conversationId": "optional"}. */
    @PostMapping("/chat")
    public ChatDtos.ChatResponse chat(@RequestBody ChatDtos.ChatRequest request) {
        return chatService.chat(request.message(), Transport.parse(request.transport()), request.conversationId());
    }

    /** Same message over both transports, side by side (no conversation memory). */
    @PostMapping("/chat/compare")
    public ChatDtos.CompareResponse compare(@RequestBody ChatDtos.CompareRequest request) {
        List<ChatDtos.ChatResponse> results = Arrays.stream(Transport.values())
                .map(t -> chatService.chat(request.message(), t, null))
                .toList();
        return new ChatDtos.CompareResponse(request.message(), results);
    }

    /** Discovery/health: negotiated protocol version and tools per transport. */
    @GetMapping("/transports")
    public List<ChatDtos.TransportInfo> transports() {
        return chatService.transports();
    }
}
