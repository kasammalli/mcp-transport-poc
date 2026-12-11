package com.example.chatapi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.modelcontextprotocol.client.McpSyncClient;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.mcp.McpToolNamePrefixGenerator;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

@Service
public class ChatService {

    private static final String SYSTEM_PROMPT = """
            You are a helpful assistant. Use the available tools whenever they can answer the question
            (for example the current server time or adding numbers). When a tool result says which
            transport served it, mention that in your answer.
            """;

    private final ChatClient chatClient;
    private final McpClientRegistry registry;
    private final MessageChatMemoryAdvisor memoryAdvisor;

    public ChatService(ChatClient.Builder chatClientBuilder, McpClientRegistry registry, ChatMemory chatMemory) {
        this.chatClient = chatClientBuilder.defaultSystem(SYSTEM_PROMPT).build();
        this.registry = registry;
        this.memoryAdvisor = MessageChatMemoryAdvisor.builder(chatMemory).build();
    }

    public ChatDtos.ChatResponse chat(String message, Transport transport, String conversationId) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("'message' is required");
        }
        McpSyncClient client = registry.get(transport);
        List<ChatDtos.ToolCall> toolCalls = Collections.synchronizedList(new ArrayList<>());

        long start = System.nanoTime();
        ChatClient.ChatClientRequestSpec request = chatClient.prompt()
                .user(message)
                .toolCallbacks(toolsFor(client, toolCalls));
        if (conversationId != null && !conversationId.isBlank()) {
            request = request.advisors(memoryAdvisor)
                    .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId));
        }
        String reply = request.call().content();
        long totalMs = (System.nanoTime() - start) / 1_000_000;

        return new ChatDtos.ChatResponse(
                transport.name().toLowerCase(),
                client.getServerInfo().name(),
                client.getCurrentInitializationResult().protocolVersion(),
                reply,
                List.copyOf(toolCalls),
                totalMs);
    }

    public List<ChatDtos.TransportInfo> transports() {
        return Arrays.stream(Transport.values()).map(t -> {
            McpSyncClient client = registry.get(t);
            return new ChatDtos.TransportInfo(
                    t.name().toLowerCase(),
                    t.connectionName(),
                    client.getServerInfo().name(),
                    client.getCurrentInitializationResult().protocolVersion(),
                    client.listTools().tools().stream().map(tool -> tool.name()).toList());
        }).toList();
    }

    /** Tools from ONE MCP connection only, so every tool call goes over the chosen transport. */
    private List<ToolCallback> toolsFor(McpSyncClient client, List<ChatDtos.ToolCall> sink) {
        ToolCallback[] callbacks = SyncMcpToolCallbackProvider.builder()
                .mcpClients(client)
                .toolNamePrefixGenerator(McpToolNamePrefixGenerator.noPrefix())
                .build()
                .getToolCallbacks();
        return Arrays.stream(callbacks)
                .<ToolCallback>map(cb -> new RecordingToolCallback(cb, sink))
                .toList();
    }
}
