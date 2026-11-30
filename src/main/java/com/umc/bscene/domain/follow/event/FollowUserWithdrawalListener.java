package com.umc.bscene.domain.follow.event;

import com.umc.bscene.domain.follow.repository.FollowRepository;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// 회원 탈퇴 시 탈퇴자의 팔로우 삭제 (밴드 팔로워 수에서 빠진다)
@Component
@RequiredArgsConstructor
public class FollowUserWithdrawalListener {

    private final FollowRepository followRepository;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        followRepository.deleteAllByUserId(event.userId());
    }
}
