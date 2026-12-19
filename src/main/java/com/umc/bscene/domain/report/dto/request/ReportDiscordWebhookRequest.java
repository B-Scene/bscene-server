package com.umc.bscene.domain.report.dto.request;

// 디스코드 웹훅 요청 본문 (운영 채널 메시지)
public record ReportDiscordWebhookRequest(
        String content
) {
}
