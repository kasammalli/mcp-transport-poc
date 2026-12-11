package com.example.chatapi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** Bad input, such as a missing message or an unknown transport. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ChatDtos.ErrorResponse> badRequest(IllegalArgumentException e) {
        return error(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    /** Anything downstream failed: the MCP server, the transport or the LLM. */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ChatDtos.ErrorResponse> upstreamFailure(RuntimeException e) {
        log.error("Upstream failure", e);
        return error(HttpStatus.BAD_GATEWAY, e.getClass().getSimpleName() + ": " + e.getMessage());
    }

    private static ResponseEntity<ChatDtos.ErrorResponse> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(new ChatDtos.ErrorResponse(status.value(), message));
    }
}
