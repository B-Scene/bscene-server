package com.umc.bscene.domain.notification.event;

import com.umc.bscene.domain.notification.repository.NotificationRepository;
import com.umc.bscene.domain.post.event.PostDeletedEvent;
import com.umc.bscene.global.notification.enums.NotificationType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// 게시물이 삭제되면 그 게시물로 이동하는 알림도 지운다 (눌러도 열 수 없는 알림이 남지 않도록)
@Component
@RequiredArgsConstructor
public class NotificationPostDeletedListener {

    private final NotificationRepository notificationRepository;

    @EventListener
    public void handle(PostDeletedEvent event) {
        notificationRepository.deleteAllByTypeAndReferenceId(NotificationType.POST, event.postId());
    }
}
