package com.umc.bscene.domain.report.port;

import com.umc.bscene.domain.report.dto.CommentReportTarget;
import com.umc.bscene.domain.report.dto.PostReportTarget;

import java.util.Optional;

/**
 * 게시물·댓글 신고가 post 도메인의 대상 정보를 조회하기 위한 포트 (adapter는 post 도메인이 구현).
 */
public interface PostPort {

    /**
     * 신고 대상 게시물을 조회합니다.
     *
     * @param postId     게시물 ID
     * @param reporterId 신고자 ID (게시물 밴드의 멤버인지 함께 판정)
     * @return 게시물이 없으면 empty
     */
    Optional<PostReportTarget> findPost(Long postId, Long reporterId);

    /**
     * 신고 대상 댓글을 조회합니다.
     *
     * @param postId    댓글이 달린 게시물 ID
     * @param commentId 댓글 ID
     * @return 댓글이 없거나 해당 게시물의 댓글이 아니면 empty
     */
    Optional<CommentReportTarget> findComment(Long postId, Long commentId);
}
