package com.umc.bscene.domain.report.dto;

// 신고 대상 댓글 정보 (PostPort 조회 결과)
public record CommentReportTarget(
        Long commentId,
        Long writerId,      // 댓글 작성자 userId (팬·밴드 명의 공통)
        String content
) {
}
