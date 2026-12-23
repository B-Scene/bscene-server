package com.umc.bscene.domain.post.adapter;

import com.umc.bscene.domain.post.port.BandPort;
import com.umc.bscene.domain.post.repository.PostCommentRepository;
import com.umc.bscene.domain.post.repository.PostRepository;
import com.umc.bscene.domain.report.dto.CommentReportTarget;
import com.umc.bscene.domain.report.dto.PostReportTarget;
import com.umc.bscene.domain.report.port.PostPort;
import lombok.RequiredArgsConstructor;

import java.util.Optional;

/**
 * 신고(report) 도메인의 PostPort를 post 도메인이 구현하는 어댑터.
 * 신고 대상 게시물·댓글의 존재와 작성자(본인 여부 판정용)를 알려준다.
 */
@RequiredArgsConstructor
public class ReportAdapter implements PostPort {

    private final PostRepository postRepository;
    private final PostCommentRepository postCommentRepository;
    private final BandPort bandPort;

    // 게시물은 밴드 명의이므로, 게시물 밴드의 승인 멤버면 본인 콘텐츠로 본다 (수정·삭제 권한과 같은 기준)
    @Override
    public Optional<PostReportTarget> findPost(Long postId, Long reporterId) {
        return postRepository.findById(postId)
                .map(post -> new PostReportTarget(
                        post.getId(),
                        bandPort.isAcceptedMember(post.getBand().getId(), reporterId)
                ));
    }

    // 다른 게시물의 댓글 id로 요청하면 없는 댓글로 본다 (PostCommentService와 같은 검증)
    @Override
    public Optional<CommentReportTarget> findComment(Long postId, Long commentId) {
        return postCommentRepository.findById(commentId)
                .filter(comment -> comment.getPost().getId().equals(postId))
                .map(comment -> new CommentReportTarget(
                        comment.getId(),
                        comment.getUser().getId(),
                        comment.getContent()
                ));
    }
}
