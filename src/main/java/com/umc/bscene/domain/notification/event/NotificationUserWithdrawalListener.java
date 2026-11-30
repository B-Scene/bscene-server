package com.umc.bscene.domain.notification.event;

import com.umc.bscene.domain.notification.repository.NotificationRepository;
import com.umc.bscene.domain.notification.repository.NotificationSettingRepository;
import com.umc.bscene.domain.notification.repository.PushTokenRepository;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// 회원 탈퇴 시 알림 내역·알림 설정·푸시 토큰 삭제 (이후 발송은 NotificationService가 탈퇴자를 건너뛴다)
@Component
@RequiredArgsConstructor
public class NotificationUserWithdrawalListener {

    private final NotificationRepository notificationRepository;
    private final NotificationSettingRepository notificationSettingRepository;
    private final PushTokenRepository pushTokenRepository;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        notificationRepository.deleteAllByUserId(event.userId());
        notificationSettingRepository.deleteAllByUserId(event.userId());
        pushTokenRepository.deleteAllByUserId(event.userId());
    }
}
