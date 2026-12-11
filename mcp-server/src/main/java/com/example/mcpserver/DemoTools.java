package com.example.mcpserver;

import java.time.LocalDateTime;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class DemoTools {

    @Value("${spring.ai.mcp.server.protocol}")
    private String protocol;

    @Tool(description = "Returns the current server time and which MCP transport served the call")
    public String serverTime() {
        return "Server time " + LocalDateTime.now() + " (served over " + protocol + " transport)";
    }

    @Tool(description = "Adds two numbers")
    public int add(@ToolParam(description = "first number") int a,
                   @ToolParam(description = "second number") int b) {
        return a + b;
    }
}
