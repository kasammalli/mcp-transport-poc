package com.example.chatapi;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.client.McpSyncClient;

import org.springframework.stereotype.Component;

/**
 * Spring AI auto-configures one McpSyncClient per connection. Their client-info name is
 * "spring-ai-mcp-client - &lt;connection-name&gt;", which is how they're matched to a Transport here.
 */
@Component
public class McpClientRegistry {

    private final Map<Transport, McpSyncClient> clients = new EnumMap<>(Transport.class);

    public McpClientRegistry(List<McpSyncClient> mcpClients) {
        for (Transport transport : Transport.values()) {
            mcpClients.stream()
                    .filter(c -> c.getClientInfo().name().endsWith(" - " + transport.connectionName()))
                    .findFirst()
                    .ifPresent(c -> clients.put(transport, c));
        }
    }

    public McpSyncClient get(Transport transport) {
        McpSyncClient client = clients.get(transport);
        if (client == null) {
            throw new IllegalStateException("No MCP connection configured for transport " + transport
                    + " (expected connection '" + transport.connectionName() + "')");
        }
        return client;
    }
}
