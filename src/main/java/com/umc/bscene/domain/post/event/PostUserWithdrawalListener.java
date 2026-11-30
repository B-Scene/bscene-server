package com.umc.bscene.domain.post.event;

import com.umc.bscene.domain.post.repository.PostCommentRepository;
import com.umc.bscene.domain.post.repository.PostLikeRepository;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 회원 탈퇴 시 게시물 도메인 정리.
 * 탈퇴자가 쓴 댓글(팬·밴드 명의 모두)과 좋아요를 삭제한다. 게시물은 밴드 소유라 남는다.
 * (팬 댓글은 팬 프로필 닉네임으로 표시되는데 팬 프로필이 삭제되므로 남겨 두면 작성자 없는 댓글이 된다)
 */
@Component
@RequiredArgsConstructor
public class PostUserWithdrawalListener {

    private final PostCommentRepository postCommentRepository;
    private final PostLikeRepository postLikeRepository;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        postCommentRepository.deleteAllByUserId(event.userId());
        postLikeRepository.deleteAllByUserId(event.userId());
    }
}
