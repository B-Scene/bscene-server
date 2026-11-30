package com.umc.bscene.domain.band.event;

import com.umc.bscene.domain.band.service.BandWithdrawalService;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// 회원 탈퇴 시 오너 권한 처리와 소속·멤버 프로필 정리 (규칙은 BandWithdrawalService 참고)
@Component
@RequiredArgsConstructor
public class BandUserWithdrawalListener {

    private final BandWithdrawalService bandWithdrawalService;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        bandWithdrawalService.withdraw(event.userId());
    }
}
