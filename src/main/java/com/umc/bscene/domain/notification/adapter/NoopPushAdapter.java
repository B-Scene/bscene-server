package com.umc.bscene.domain.notification.adapter;

import com.umc.bscene.domain.notification.dto.response.PushSendResult;
import com.umc.bscene.domain.notification.enums.PushPlatform;
import com.umc.bscene.domain.notification.port.PushPort;

import java.util.Map;

public class NoopPushAdapter implements PushPort {

    @Override
    public PushSendResult send(
            String targetToken,
            PushPlatform platform,
            String title,
            String body,
            Map<String, String> data
    ) {
        return PushSendResult.skipped();
    }
}
