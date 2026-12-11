package com.example.chatapi;

import java.util.List;

/** Request/response bodies for the REST API. */
public final class ChatDtos {

    private ChatDtos() {
    }

    /** POST /api/chat. conversationId is optional and keeps multi-turn context when set. */
    public record ChatRequest(String message, String transport, String conversationId) {
    }

    /** POST /api/chat/compare: same message sent over both transports. */
    public record CompareRequest(String message) {
    }

    public record ToolCall(String tool, String args, String result, long latencyMs) {
    }

    public record ChatResponse(String transport,
                               String server,
                               String protocolVersion,
                               String reply,
                               List<ToolCall> toolCalls,
                               long totalMs) {
    }

    public record CompareResponse(String message, List<ChatResponse> results) {
    }

    public record TransportInfo(String transport,
                                String connection,
                                String server,
                                String protocolVersion,
                                List<String> tools) {
    }

    public record ErrorResponse(int status, String error) {
    }
}
