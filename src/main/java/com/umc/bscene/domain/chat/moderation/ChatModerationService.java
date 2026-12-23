package com.umc.bscene.domain.chat.moderation;

import com.umc.bscene.domain.chat.enums.code.error.ChatErrorCode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ChatModerationService {
    public enum Channel { LIVE, DM }
    private final StringRedisTemplate redis;
    private final ChatContentFilter filter;
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> SCRIPT = new DefaultRedisScript<>();
    static {
        SCRIPT.setLocation(new ClassPathResource("chat/moderate.lua"));
        SCRIPT.setResultType(List.class);
    }

    public ChatModerationService(StringRedisTemplate redis, ChatContentFilter filter) {
        this.redis = redis;
        this.filter = filter;
    }

    public void check(Channel channel, Long roomId, Long userId, String content) {
        String normalized = filter.duplicateKey(content);
        int reason = switch (filter.classify(content)) {
            case NONE -> 0;
            case LINK -> 3;
            case PROFANITY -> 4;
        };
        List<?> result;
        try {
            result = redis.execute(SCRIPT,
                    List.of("chat:moderation:" + channel.name().toLowerCase(java.util.Locale.ROOT)
                            + ":" + roomId + ":" + userId),
                    normalized, String.valueOf(normalized.codePointCount(0, normalized.length())), String.valueOf(reason));
        } catch (DataAccessException exception) {
            throw new ChatModerationException(ChatErrorCode.MODERATION_UNAVAILABLE, null);
        }
        if (result == null || result.size() != 2 || !(result.get(0) instanceof Number code)
                || !(result.get(1) instanceof Number retry)) {
            throw new ChatModerationException(ChatErrorCode.MODERATION_UNAVAILABLE, null);
        }
        ChatErrorCode error = switch (code.intValue()) {
            case 0 -> null;
            case 1 -> ChatErrorCode.MESSAGE_RATE_LIMITED;
            case 2 -> ChatErrorCode.MESSAGE_REPEATED;
            case 3 -> ChatErrorCode.MESSAGE_LINK_BLOCKED;
            case 4 -> ChatErrorCode.MESSAGE_PROFANITY_BLOCKED;
            case 5 -> ChatErrorCode.CHAT_TEMPORARILY_MUTED;
            default -> ChatErrorCode.MODERATION_UNAVAILABLE;
        };
        if (error != null) {
            Long retrySeconds = retry.longValue() > 0 ? (retry.longValue() + 999) / 1000 : null;
            throw new ChatModerationException(error, retrySeconds);
        }
    }
}
