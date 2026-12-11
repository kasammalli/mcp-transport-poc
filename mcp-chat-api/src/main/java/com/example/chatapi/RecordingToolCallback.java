package com.example.chatapi;

import java.util.List;

import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

/**
 * Decorates an MCP ToolCallback and records each call made through it (name, args, result,
 * latency) so the API response can show which tools ran over which transport and how long they took.
 */
class RecordingToolCallback implements ToolCallback {

    private final ToolCallback delegate;
    private final List<ChatDtos.ToolCall> sink;

    RecordingToolCallback(ToolCallback delegate, List<ChatDtos.ToolCall> sink) {
        this.delegate = delegate;
        this.sink = sink;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return delegate.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
        return record(toolInput, () -> delegate.call(toolInput));
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        return record(toolInput, () -> delegate.call(toolInput, toolContext));
    }

    private String record(String toolInput, java.util.function.Supplier<String> invocation) {
        long start = System.nanoTime();
        String result = null;
        try {
            result = invocation.get();
            return result;
        } catch (RuntimeException e) {
            result = "ERROR: " + e.getMessage();
            throw e;
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            sink.add(new ChatDtos.ToolCall(getToolDefinition().name(), toolInput, result, ms));
        }
    }
}
