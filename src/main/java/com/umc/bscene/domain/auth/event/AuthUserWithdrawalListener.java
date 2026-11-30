package com.umc.bscene.domain.auth.event;

import com.umc.bscene.domain.auth.repository.credential.LocalCredentialRepository;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// 회원 탈퇴 시 로컬 로그인 자격증명(아이디·비밀번호 해시) 삭제. 약관 동의 이력은 동의 증빙으로 남긴다
@Component
@RequiredArgsConstructor
public class AuthUserWithdrawalListener {

    private final LocalCredentialRepository localCredentialRepository;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        localCredentialRepository.deleteAllByUserId(event.userId());
    }
}
