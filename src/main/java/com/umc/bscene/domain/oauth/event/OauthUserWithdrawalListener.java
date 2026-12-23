package com.umc.bscene.domain.oauth.event;

import com.umc.bscene.domain.oauth.entity.OauthAccount;
import com.umc.bscene.domain.oauth.enums.SocialProvider;
import com.umc.bscene.domain.oauth.repository.OauthAccountRepository;
import com.umc.bscene.domain.oauth.service.AppleCredentialService;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import com.umc.bscene.global.security.oauth.kakao.KakaoUnlinkClient;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;

/**
 * 회원 탈퇴 시 소셜 연결 정리.
 * 소셜 연결(OauthAccount)을 삭제해 같은 소셜 계정으로 새 회원가입을 할 수 있게 하고,
 * Apple 계정은 연결 해제(revoke)를 예약한다 (App Store 계정 삭제 요건).
 * 카카오 계정은 탈퇴 트랜잭션이 커밋된 뒤 카카오 앱 연결을 끊는다(unlink).
 * 롤백된 탈퇴로 연결만 끊기는 일이 없도록 커밋 후에 호출하고, 실패해도 탈퇴는 되돌리지 않는다(로그만 남김).
 * 구글은 신규 로그인을 지원하지 않는 보존용 데이터라 서비스 내 연결만 삭제한다.
 */
@Component
@RequiredArgsConstructor
public class OauthUserWithdrawalListener {

    private final OauthAccountRepository oauthAccountRepository;
    private final AppleCredentialService appleCredentialService;
    private final KakaoUnlinkClient kakaoUnlinkClient;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        List<String> kakaoUserIds = new ArrayList<>();
        for (OauthAccount account : oauthAccountRepository.findAllByUser_Id(event.userId())) {
            if (account.getProvider() == SocialProvider.APPLE) {
                appleCredentialService.queueRevocationOnWithdrawal(account.getProviderUid());
            } else if (account.getProvider() == SocialProvider.KAKAO) {
                kakaoUserIds.add(account.getProviderUid());
            }
        }
        oauthAccountRepository.deleteAllByUserId(event.userId());
        unlinkKakaoAfterCommit(kakaoUserIds);
    }

    private void unlinkKakaoAfterCommit(List<String> kakaoUserIds) {
        if (kakaoUserIds.isEmpty()) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            kakaoUserIds.forEach(kakaoUnlinkClient::unlink);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                kakaoUserIds.forEach(kakaoUnlinkClient::unlink);
            }
        });
    }
}
