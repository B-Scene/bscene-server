package com.umc.bscene.domain.performance.service;

import com.umc.bscene.domain.performance.dto.PerformancePushMessage;
import com.umc.bscene.domain.performance.entity.Performance;
import com.umc.bscene.domain.performance.entity.PerformanceParticipation;
import com.umc.bscene.domain.performance.enums.ParticipationStatus;
import com.umc.bscene.domain.performance.enums.PerformanceStatus;
import com.umc.bscene.domain.performance.port.NotifyPort;
import com.umc.bscene.domain.performance.repository.PerformanceParticipationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PerformanceReminderService {

    private final PerformanceParticipationRepository performanceParticipationRepository;
    private final NotifyPort notifyPort;

    // 공연 며칠 전에 사전 알림을 보낼지
    static final int REMINDER_DAYS_BEFORE = 3;
    // 그날 몇 시에 보낼지 (한국 시간). 정책상 자정 발송
    static final LocalTime REMINDER_SEND_TIME = LocalTime.MIDNIGHT;

    // 공연 REMINDER_DAYS_BEFORE 일 전 REMINDER_SEND_TIME 에 알림 설정 사용자에게 푸시 알림 발송
    // - 스케줄러는 주기적으로 호출한다. 발송 시각에 서버가 내려가 있었어도 같은 날 안에는 뒤늦게 발송된다
    //   (이미 받은 사람은 reminderSentAt 으로 걸러져 다시 받지 않는다)
    // - 발송 시각 이후에 알림을 설정한 사람은 대상에서 뺀다. 알림 설정 자체는 되지만 지난 알림은 보내지 않는다
    // - 공연까지 REMINDER_DAYS_BEFORE 일이 안 남은 시점에 설정한 사람도 같은 이유로 알림을 받지 않는다
    // now 는 한국 시간이어야 한다. 알림 설정 시각(createdAt)도 서버 시간대(TZ=Asia/Seoul) 기준이라 같은 기준으로 비교된다
    @Transactional
    public void sendUpcomingReminders(LocalDateTime now) {
        LocalDateTime sendAt = now.toLocalDate().atTime(REMINDER_SEND_TIME);
        if (now.isBefore(sendAt)) {
            return;
        }

        List<PerformanceParticipation> targets =
                performanceParticipationRepository.findReminderTargets(
                        ParticipationStatus.SCHEDULED,
                        PerformanceStatus.ACTIVE,
                        now.toLocalDate().plusDays(REMINDER_DAYS_BEFORE),
                        sendAt
                );

        Map<Long, List<PerformanceParticipation>> targetsByPerformanceId =
                targets.stream()
                        .collect(Collectors.groupingBy(
                                target -> target.getPerformance().getId()
                        ));

        for (List<PerformanceParticipation> performanceTargets
                : targetsByPerformanceId.values()) {
            sendReminder(performanceTargets, now);
        }
    }

    // 같은 공연을 설정한 사용자들을 모아 한 번의 알림 발송 요청으로 전달
    private void sendReminder(
            List<PerformanceParticipation> targets,
            LocalDateTime sentAt
    ) {
        Performance performance = targets.getFirst().getPerformance();

        List<Long> receiverIds = targets.stream()
                .map(target -> target.getUser().getId())
                .toList();

        PerformancePushMessage message = PerformancePushMessage.reminder(
                performance.getBand().getName(),
                performance.getTitle(),
                performance.getId(),
                REMINDER_DAYS_BEFORE
        );

        notifyPort.notify(receiverIds, message);

        targets.forEach(target -> target.markReminderSent(sentAt));
    }
}