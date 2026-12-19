package com.umc.bscene.domain.report.response.code;

import com.umc.bscene.global.response.code.BaseResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import static com.umc.bscene.global.constant.StaticValue.CREATED;

@Getter
@RequiredArgsConstructor
public enum ReportSuccessCode implements BaseResponseCode {

    POST_REPORT_SUCCESS(CREATED, "REPORT201_1", "콘텐츠 신고가 접수됐어요."),
    COMMENT_REPORT_SUCCESS(CREATED, "REPORT201_2", "댓글 신고가 접수됐어요.");

    private final int status;
    private final String code;
    private final String message;
}
