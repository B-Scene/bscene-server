package com.umc.bscene.domain.oauth.event;

import com.umc.bscene.domain.oauth.entity.OauthAccount;
import com.umc.bscene.domain.oauth.enums.SocialProvider;
import com.umc.bscene.domain.oauth.repository.OauthAccountRepository;
import com.umc.bscene.domain.oauth.service.AppleCredentialService;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 회원 탈퇴 시 소셜 연결 정리.
 * 소셜 연결(OauthAccount)을 삭제해 같은 소셜 계정으로 새 회원가입을 할 수 있게 하고,
 * Apple 계정은 연결 해제(revoke)를 예약한다 (App Store 계정 삭제 요건).
 * 카카오는 서버 측 연결 끊기(unlink)를 아직 호출하지 않는다 — 서비스 내 연결만 삭제된다.
 */
@Component
@RequiredArgsConstructor
public class OauthUserWithdrawalListener {

    private final OauthAccountRepository oauthAccountRepository;
    private final AppleCredentialService appleCredentialService;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        for (OauthAccount account : oauthAccountRepository.findAllByUser_Id(event.userId())) {
            if (account.getProvider() == SocialProvider.APPLE) {
                appleCredentialService.queueRevocationOnWithdrawal(account.getProviderUid());
            }
        }
        oauthAccountRepository.deleteAllByUserId(event.userId());
    }
}
