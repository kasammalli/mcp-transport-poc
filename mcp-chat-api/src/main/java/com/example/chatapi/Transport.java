package com.example.chatapi;

import java.util.Arrays;
import java.util.stream.Collectors;

/** The MCP transport a request should use, mapped to its connection name in application.properties. */
public enum Transport {

    SSE("sse-server"),
    STREAMABLE("streamable-server");

    private final String connectionName;

    Transport(String connectionName) {
        this.connectionName = connectionName;
    }

    public String connectionName() {
        return connectionName;
    }

    /** Case-insensitive parse; "sse" or "streamable". */
    public static Transport parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("'transport' is required: one of " + allowed());
        }
        return Arrays.stream(values())
                .filter(t -> t.name().equalsIgnoreCase(value.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown transport '" + value + "', expected one of " + allowed()));
    }

    private static String allowed() {
        return Arrays.stream(values()).map(t -> t.name().toLowerCase()).collect(Collectors.joining(", "));
    }
}
