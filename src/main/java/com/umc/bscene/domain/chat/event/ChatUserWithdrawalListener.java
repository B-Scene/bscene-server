package com.umc.bscene.domain.chat.event;

import com.umc.bscene.domain.chat.repository.ChatRoomRepository;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 회원 탈퇴 시 1:1 대화방 정리.
 * 대화 기록은 상대방을 위해 남기고 탈퇴자만 모든 방에서 나간 상태로 바꾼다.
 * 메시지의 발신자 이름은 익명화된 사용자 이름("탈퇴한 사용자")으로 보인다.
 */
@Component
@RequiredArgsConstructor
public class ChatUserWithdrawalListener {

    private final ChatRoomRepository chatRoomRepository;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        LocalDateTime now = LocalDateTime.now();
        chatRoomRepository.leaveAllAsSender(event.userId(), now);
        chatRoomRepository.leaveAllAsRecipient(event.userId(), now);
    }
}
