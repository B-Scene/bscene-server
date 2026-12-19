package com.umc.bscene.domain.report.enums;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

// 운영 채널로 보내는 게시물·댓글 신고 알림 템플릿 (라이브 신고는 stream의 DiscordEventMessage)
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
@Getter
public enum ReportDiscordMessage {

    POST_REPORT_EVENT(
            """
                    ## 🚨 게시물 신고
                    - 신고 기본 키 : %d
                    - 신고자 기본 키 : %d
                    - 게시물 기본 키 : %d
                    - 신고 유형 : %s
                    - 상세 설명 : %s
                    """
    ),
    COMMENT_REPORT_EVENT(
            """
                    ## 🚨 게시물 댓글 신고
                    - 신고 기본 키 : %d
                    - 신고자 기본 키 : %d
                    - 댓글 기본 키 : %d
                    - 댓글 작성자 기본 키 : %d
                    - 신고 유형 : %s
                    - 댓글 내용 : %s
                    """
    );

    private final String content;
}
