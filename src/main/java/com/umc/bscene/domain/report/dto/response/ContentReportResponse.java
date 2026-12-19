package com.umc.bscene.domain.report.dto.response;

import com.umc.bscene.domain.report.entity.ContentReport;
import com.umc.bscene.domain.report.enums.ReportTargetType;

// 게시물·댓글 신고 접수 응답
public record ContentReportResponse(
        ReportTargetType targetType,
        Long targetId       // POST면 postId, COMMENT면 commentId
) {

    public static ContentReportResponse from(ContentReport report) {
        return new ContentReportResponse(report.getTargetType(), report.getTargetId());
    }
}
