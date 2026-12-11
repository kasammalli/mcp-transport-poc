package com.example.chatapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * REST API for chatbot-style consumers. A Claude model answers each message and calls the
 * MCP tools over the transport the caller chose: legacy HTTP+SSE or Streamable HTTP.
 */
@SpringBootApplication
public class McpChatApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpChatApiApplication.class, args);
    }
}
