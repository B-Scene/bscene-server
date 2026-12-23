package com.umc.bscene.domain.report.response.code;

import com.umc.bscene.global.response.code.BaseResponseCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import static com.umc.bscene.global.constant.StaticValue.*;

@Getter
@RequiredArgsConstructor
public enum ReportErrorCode implements BaseResponseCode {

    SELF_POST_REPORT_NOT_ALLOWED(BAD_REQUEST, "REPORT400_1", "소속 밴드의 콘텐츠는 신고할 수 없어요."),
    SELF_COMMENT_REPORT_NOT_ALLOWED(BAD_REQUEST, "REPORT400_2", "본인이 작성한 댓글은 신고할 수 없어요."),

    POST_NOT_FOUND(NOT_FOUND, "REPORT404_1", "신고할 콘텐츠를 찾을 수 없어요."),
    COMMENT_NOT_FOUND(NOT_FOUND, "REPORT404_2", "신고할 댓글을 찾을 수 없어요."),

    POST_ALREADY_REPORTED(CONFLICT, "REPORT409_1", "이미 신고한 콘텐츠예요."),
    COMMENT_ALREADY_REPORTED(CONFLICT, "REPORT409_2", "이미 신고한 댓글이에요.");

    private final int status;
    private final String code;
    private final String message;
}
