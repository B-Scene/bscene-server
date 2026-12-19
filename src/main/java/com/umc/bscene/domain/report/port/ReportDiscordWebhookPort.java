package com.umc.bscene.domain.report.port;

import com.umc.bscene.domain.report.dto.request.ReportDiscordWebhookRequest;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.PostExchange;

// 게시물·댓글 신고 알림용 디스코드 웹훅 (ReportConfig가 "discord" HTTP 서비스 그룹으로 등록, base-url은 그룹 설정을 따른다)
public interface ReportDiscordWebhookPort {

    @PostExchange
    void send(@RequestBody ReportDiscordWebhookRequest request);
}
