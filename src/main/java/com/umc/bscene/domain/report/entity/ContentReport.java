package com.umc.bscene.domain.report.entity;

import com.umc.bscene.domain.report.enums.ReportTargetType;
import com.umc.bscene.domain.stream.enums.ReportType;
import com.umc.bscene.global.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * 게시물·댓글 신고 이력. 테이블은 V64이 만든다.
 * 대상·신고자는 FK 없이 ID만 보관해, 게시물·댓글이 지워지거나 회원이 탈퇴해도 신고 이력이 남는다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "content_report",
        uniqueConstraints = {
                // 같은 신고자가 같은 대상을 중복 신고하지 못하도록 방지 (동시 요청의 최종 방어선)
                @UniqueConstraint(
                        name = "uk_content_report_reporter_target",
                        columnNames = {"reporter_id", "target_type", "target_id"}
                )
        }
)
public class ContentReport extends BaseEntity {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false)
    private ReportTargetType targetType;

    // 게시물 신고면 postId, 댓글 신고면 commentId
    @Column(name = "target_id", nullable = false)
    private Long targetId;

    @Column(name = "reporter_id", nullable = false)
    private Long reporterId;

    // 댓글 신고일 때 댓글 작성자 (게시물 신고는 null)
    @Column(name = "comment_writer_id")
    private Long commentWriterId;

    // 댓글 신고일 때 신고 시점의 댓글 내용. 댓글이 수정·삭제돼도 운영자가 확인할 수 있도록 스냅샷으로 보관
    @Column(name = "comment_content", length = 500)
    private String commentContent;

    @Enumerated(EnumType.STRING)
    @Column(name = "report_type", nullable = false)
    private ReportType reportType;

    // 신고자가 '자세히 적기'에 쓴 내용 (게시물 신고만, 선택)
    @Column(length = 500)
    private String detail;

    // 디스코드 알림 발송 완료 시각. null이면 미발송으로 간주되어 재발송 스캔 대상이 된다
    @Column
    private LocalDateTime discordNotifiedAt;

    // id는 DB가, discordNotifiedAt은 발송 후 벌크 UPDATE가 채우므로 빌더에서 받지 않는다
    @Builder
    private ContentReport(
            ReportTargetType targetType,
            Long targetId,
            Long reporterId,
            Long commentWriterId,
            String commentContent,
            ReportType reportType,
            String detail
    ) {
        this.targetType = targetType;
        this.targetId = targetId;
        this.reporterId = reporterId;
        this.commentWriterId = commentWriterId;
        this.commentContent = commentContent;
        this.reportType = reportType;
        this.detail = detail;
    }
}
