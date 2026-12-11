package com.example.mcpserver;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class McpServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpServerApplication.class, args);
    }

    /** Same tools are exposed regardless of transport - only the wire protocol differs. */
    @Bean
    ToolCallbackProvider tools(DemoTools demoTools) {
        return MethodToolCallbackProvider.builder().toolObjects(demoTools).build();
    }
}
