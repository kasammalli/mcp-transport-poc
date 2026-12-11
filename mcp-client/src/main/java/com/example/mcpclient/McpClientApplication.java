package com.example.mcpclient;

import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class McpClientApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpClientApplication.class, args);
    }

    /**
     * Spring AI creates one McpSyncClient per configured connection
     * (one SSE, one Streamable HTTP). The calling code is identical for both:
     * the transport is purely a configuration concern.
     */
    @Bean
    CommandLineRunner demo(List<McpSyncClient> clients) {
        return args -> {
            for (McpSyncClient client : clients) {
                System.out.println("\n==================================================");
                System.out.println("Client : " + client.getClientInfo().name());
                System.out.println("Server : " + client.getServerInfo().name()
                        + " (protocol version negotiated: " + client.getCurrentInitializationResult().protocolVersion() + ")");

                System.out.println("Tools  : " + client.listTools().tools().stream().map(t -> t.name()).toList());

                long start = System.nanoTime();
                CallToolResult time = client.callTool(new CallToolRequest("serverTime", Map.of()));
                CallToolResult sum = client.callTool(new CallToolRequest("add", Map.of("a", 2, "b", 3)));
                long ms = (System.nanoTime() - start) / 1_000_000;

                System.out.println("serverTime -> " + text(time));
                System.out.println("add(2,3)   -> " + text(sum));
                System.out.println("2 calls took " + ms + " ms");
            }
            System.out.println("==================================================\n");
        };
    }

    private static String text(CallToolResult result) {
        return result.content().stream()
                .filter(TextContent.class::isInstance)
                .map(c -> ((TextContent) c).text())
                .findFirst().orElse("<no text>");
    }
}
