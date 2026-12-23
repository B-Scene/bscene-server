package com.umc.bscene.domain.oauth.event;

import com.umc.bscene.domain.oauth.entity.OauthAccount;
import com.umc.bscene.domain.oauth.enums.SocialProvider;
import com.umc.bscene.domain.oauth.repository.OauthAccountRepository;
import com.umc.bscene.domain.oauth.service.AppleCredentialService;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import com.umc.bscene.global.security.oauth.kakao.KakaoUnlinkClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("OauthUserWithdrawalListener")
class OauthUserWithdrawalListenerTest {

    private static final long USER_ID = 7L;

    private OauthAccountRepository accounts;
    private AppleCredentialService appleCredentialService;
    private KakaoUnlinkClient kakaoUnlinkClient;
    private OauthUserWithdrawalListener listener;

    @BeforeEach
    void setUp() {
        accounts = mock(OauthAccountRepository.class);
        appleCredentialService = mock(AppleCredentialService.class);
        kakaoUnlinkClient = mock(KakaoUnlinkClient.class);
        listener = new OauthUserWithdrawalListener(accounts, appleCredentialService, kakaoUnlinkClient);
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private static OauthAccount account(SocialProvider provider, String providerUid) {
        return OauthAccount.builder().provider(provider).providerUid(providerUid).email("a@b.c").build();
    }

    @Test
    @DisplayName("카카오 연결 해제는 커밋 후에 호출하고, 연결 정보는 즉시 삭제한다")
    void unlinksKakaoAfterCommit() {
        when(accounts.findAllByUser_Id(USER_ID)).thenReturn(List.of(account(SocialProvider.KAKAO, "4210000001")));
        TransactionSynchronizationManager.initSynchronization();

        listener.handle(new UserWithdrawnEvent(USER_ID));

        verify(accounts).deleteAllByUserId(USER_ID);
        verify(kakaoUnlinkClient, never()).unlink(any());

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(kakaoUnlinkClient).unlink("4210000001");
    }

    @Test
    @DisplayName("롤백되면 카카오 연결 해제를 호출하지 않는다")
    void doesNotUnlinkOnRollback() {
        when(accounts.findAllByUser_Id(USER_ID)).thenReturn(List.of(account(SocialProvider.KAKAO, "4210000001")));
        TransactionSynchronizationManager.initSynchronization();

        listener.handle(new UserWithdrawnEvent(USER_ID));
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(kakaoUnlinkClient, never()).unlink(any());
    }

    @Test
    @DisplayName("Apple 은 연결 해제를 예약하고 카카오 해제는 호출하지 않는다")
    void queuesAppleRevocationOnly() {
        when(accounts.findAllByUser_Id(USER_ID)).thenReturn(List.of(
                account(SocialProvider.APPLE, "apple-sub"),
                account(SocialProvider.GOOGLE, "google-sub")));
        TransactionSynchronizationManager.initSynchronization();

        listener.handle(new UserWithdrawnEvent(USER_ID));
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(appleCredentialService).queueRevocationOnWithdrawal("apple-sub");
        verify(kakaoUnlinkClient, never()).unlink(any());
        verify(accounts).deleteAllByUserId(USER_ID);
    }
}
