package com.umc.bscene.domain.notification.port;

import com.umc.bscene.domain.notification.dto.response.PushSendResult;
import com.umc.bscene.domain.notification.enums.PushPlatform;

import java.util.Map;

public interface PushPort {

    PushSendResult send(
            String targetToken,
            PushPlatform platform,
            String title,
            String body,
            Map<String, String> data
    );
}
