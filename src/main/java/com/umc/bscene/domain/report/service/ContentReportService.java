package com.umc.bscene.domain.report.service;

import com.umc.bscene.domain.report.dto.CommentReportTarget;
import com.umc.bscene.domain.report.dto.PostReportTarget;
import com.umc.bscene.domain.report.dto.request.CommentReportRequest;
import com.umc.bscene.domain.report.dto.request.PostReportRequest;
import com.umc.bscene.domain.report.dto.response.ContentReportResponse;
import com.umc.bscene.domain.report.entity.ContentReport;
import com.umc.bscene.domain.report.enums.ReportTargetType;
import com.umc.bscene.domain.report.exception.ReportException;
import com.umc.bscene.domain.report.port.PostPort;
import com.umc.bscene.domain.report.repository.ContentReportRepository;
import com.umc.bscene.domain.report.response.code.ReportErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@RequiredArgsConstructor
public class ContentReportService {

    private final ContentReportRepository contentReportRepository;
    private final PostPort postPort;
    private final ContentReportDiscordSender contentReportDiscordSender;

    // 게시물(콘텐츠) 신고
    @Transactional
    public ContentReportResponse reportPost(Long reporterId, Long postId, PostReportRequest request) {
        PostReportTarget post = postPort.findPost(postId, reporterId)
                .orElseThrow(() -> new ReportException(ReportErrorCode.POST_NOT_FOUND));

        // 게시물은 밴드 명의로 올라가므로, 그 밴드의 멤버에게는 본인 콘텐츠다
        if (post.reporterIsBandMember())
            throw new ReportException(ReportErrorCode.SELF_POST_REPORT_NOT_ALLOWED);

        return save(
                ContentReport.builder()
                        .targetType(ReportTargetType.POST)
                        .targetId(post.postId())
                        .reporterId(reporterId)
                        .reportType(request.reportType())
                        .detail(request.detail())
                        .build(),
                ReportErrorCode.POST_ALREADY_REPORTED
        );
    }

    // 게시물 댓글 신고 (작성자와 내용은 신고 시점 스냅샷으로 보관)
    @Transactional
    public ContentReportResponse reportComment(Long reporterId, Long postId, Long commentId, CommentReportRequest request) {
        CommentReportTarget comment = postPort.findComment(postId, commentId)
                .orElseThrow(() -> new ReportException(ReportErrorCode.COMMENT_NOT_FOUND));

        if (comment.writerId().equals(reporterId))
            throw new ReportException(ReportErrorCode.SELF_COMMENT_REPORT_NOT_ALLOWED);

        return save(
                ContentReport.builder()
                        .targetType(ReportTargetType.COMMENT)
                        .targetId(comment.commentId())
                        .reporterId(reporterId)
                        .commentWriterId(comment.writerId())
                        .commentContent(comment.content())
                        .reportType(request.reportType())
                        .build(),
                ReportErrorCode.COMMENT_ALREADY_REPORTED
        );
    }

    private ContentReportResponse save(ContentReport report, ReportErrorCode alreadyReported) {
        // 같은 대상 중복 신고 방어 (이력 중복 적재 및 디스코드 알림 스팸 방지)
        if (contentReportRepository.existsByReporterIdAndTargetTypeAndTargetId(
                report.getReporterId(), report.getTargetType(), report.getTargetId()))
            throw new ReportException(alreadyReported);

        ContentReport saved;
        try {
            saved = contentReportRepository.save(report);
        } catch (DataIntegrityViolationException e) {
            // 동시 요청이 위 중복 검사를 함께 통과한 경우 unique 제약이 최종 방어
            throw new ReportException(alreadyReported);
        }

        // 신고가 커밋되면 디스코드로 알림을 즉시 발송 시도한다 (비동기, 실패 시 스케줄러가 재발송)
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                contentReportDiscordSender.sendReportNotificationAsync(saved.getId());
            }
        });

        return ContentReportResponse.from(saved);
    }
}
