package com.umc.bscene.domain.chat.dto.response;

@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
public record ChatWebSocketErrorData(
        String code,
        String message,
        Long retryAfterSeconds
) {
    public ChatWebSocketErrorData(String code, String message) {
        this(code, message, null);
    }
}
