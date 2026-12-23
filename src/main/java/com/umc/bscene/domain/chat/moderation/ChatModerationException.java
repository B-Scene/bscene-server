package com.umc.bscene.domain.chat.moderation;

import com.umc.bscene.domain.chat.enums.code.error.ChatErrorCode;
import com.umc.bscene.domain.chat.exception.ChatException;
import lombok.Getter;

@Getter
public class ChatModerationException extends ChatException {
    private final Long retryAfterSeconds;

    public ChatModerationException(ChatErrorCode code, Long retryAfterSeconds) {
        super(code);
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
