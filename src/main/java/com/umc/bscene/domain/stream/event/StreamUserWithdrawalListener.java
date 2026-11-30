package com.umc.bscene.domain.stream.event;

import com.umc.bscene.domain.stream.enums.StreamMemberStatus;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.domain.stream.enums.code.error.StreamErrorCode;
import com.umc.bscene.domain.stream.exception.StreamException;
import com.umc.bscene.domain.stream.repository.AudioStreamRepository;
import com.umc.bscene.domain.stream.repository.LiveAlarmRepository;
import com.umc.bscene.domain.stream.repository.StreamMemberRepository;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 회원 탈퇴 시 라이브 도메인 정리.
 * - 진행 중(OPEN)인 라이브의 송출자·확정 공동 진행자면 탈퇴를 막는다 (방송 중 송출 권한이 사라지는 것 방지).
 *   다른 리스너보다 먼저 실행해 정리 작업 전에 거절한다.
 * - 본인이 송출자인 예약 라이브는 취소하고, 남의 예약 라이브에 잡힌 공동 진행 행은 삭제한다.
 * - 진행·종료된 라이브의 이력(StreamMember, 신고 이력)은 익명화된 사용자 행을 가리킨 채 보존한다.
 */
@Component
@RequiredArgsConstructor
public class StreamUserWithdrawalListener {

    private final AudioStreamRepository audioStreamRepository;
    private final StreamMemberRepository streamMemberRepository;
    private final LiveAlarmRepository liveAlarmRepository;

    @EventListener
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public void handle(UserWithdrawnEvent event) {
        Long userId = event.userId();

        boolean broadcasting = Boolean.TRUE.equals(
                audioStreamRepository.existsByBroadcasterIdAndStatus(userId, StreamStatus.OPEN));
        boolean coHosting = Boolean.TRUE.equals(
                streamMemberRepository.existsByIdWithStatuses(userId, StreamMemberStatus.ACCEPTED, StreamStatus.OPEN));
        if (broadcasting || coHosting) {
            throw new StreamException(StreamErrorCode.LIVE_IN_PROGRESS_ON_WITHDRAWAL);
        }

        List<Long> scheduledIds = audioStreamRepository.findIdsByBroadcasterIdAndStatus(userId, StreamStatus.SCHEDULED);
        if (!scheduledIds.isEmpty()) {
            audioStreamRepository.cancelAllIfScheduled(scheduledIds, LocalDateTime.now());
            streamMemberRepository.deleteAllOfCanceledStreams(scheduledIds);
        }

        streamMemberRepository.deleteAllOfUserInScheduledStreams(userId);
        liveAlarmRepository.deleteAllByUserId(userId);
    }
}
