package com.umc.bscene.domain.report.dto;

// 신고 대상 게시물 정보 (PostPort 조회 결과)
public record PostReportTarget(
        Long postId,
        boolean reporterIsBandMember    // 신고자가 게시물을 올린 밴드의 승인 멤버인지 (본인 콘텐츠 판정)
) {
}
