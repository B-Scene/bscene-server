package com.umc.bscene.domain.performance.service;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.performance.dto.PerformancePushMessage;
import com.umc.bscene.domain.performance.entity.Performance;
import com.umc.bscene.domain.performance.entity.PerformanceParticipation;
import com.umc.bscene.domain.performance.enums.AgeRating;
import com.umc.bscene.domain.performance.enums.ParticipationStatus;
import com.umc.bscene.domain.performance.enums.PerformanceStatus;
import com.umc.bscene.domain.performance.port.NotifyPort;
import com.umc.bscene.domain.performance.repository.PerformanceParticipationRepository;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.global.notification.message.PushMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// 공연 사전 알림(공연 3일 전 00시) 발송 단위테스트.
@ExtendWith(MockitoExtension.class)
class PerformanceReminderServiceTest {

    @Mock
    private PerformanceParticipationRepository performanceParticipationRepository;
    @Mock
    private NotifyPort notifyPort;

    private PerformanceReminderService service;

    // 스케줄러가 3월 10일 00시 정각에 호출한 상황
    private static final LocalDateTime NOW = LocalDateTime.of(2027, 3, 10, 0, 0);
    private static final LocalDate TODAY = NOW.toLocalDate();

    @BeforeEach
    void setUp() {
        service = new PerformanceReminderService(performanceParticipationRepository, notifyPort);
    }

    @Test
    void 오늘로부터_3일_뒤_공연을_오늘_00시_이전에_설정한_사람을_대상으로_조회한다() {
        when(performanceParticipationRepository.findReminderTargets(any(), any(), any(), any()))
                .thenReturn(List.of());

        service.sendUpcomingReminders(NOW);

        verify(performanceParticipationRepository).findReminderTargets(
                ParticipationStatus.SCHEDULED,
                PerformanceStatus.ACTIVE,
                LocalDate.of(2027, 3, 13),
                LocalDateTime.of(2027, 3, 10, 0, 0));
        verify(notifyPort, never()).notify(any(), any());
    }

    @Test
    void 같은_날_뒤늦게_호출돼도_발송_기준_시각은_그날_00시다() {
        when(performanceParticipationRepository.findReminderTargets(any(), any(), any(), any()))
                .thenReturn(List.of());

        // 00시에 서버가 내려가 있다가 오후에 올라온 경우
        service.sendUpcomingReminders(LocalDateTime.of(2027, 3, 10, 15, 30));

        verify(performanceParticipationRepository).findReminderTargets(
                ParticipationStatus.SCHEDULED,
                PerformanceStatus.ACTIVE,
                LocalDate.of(2027, 3, 13),
                LocalDateTime.of(2027, 3, 10, 0, 0));
    }

    @Test
    void 대상자에게_3일_전_알림을_보내고_발송_시각을_기록한다() {
        PerformanceParticipation target = participation(1L, performance(100L, "공연"));
        when(performanceParticipationRepository.findReminderTargets(any(), any(), any(), any()))
                .thenReturn(List.of(target));

        service.sendUpcomingReminders(NOW);

        ArgumentCaptor<PushMessage> messageCaptor = ArgumentCaptor.captor();
        verify(notifyPort).notify(eq(List.of(1L)), messageCaptor.capture());
        PerformancePushMessage message = (PerformancePushMessage) messageCaptor.getValue();
        assertEquals("공연 3일 전이에요", message.title());
        assertEquals("밴드의 '공연' 공연이 3일 뒤에 열려요.", message.body());
        assertEquals(100L, message.referenceId());
        // 발송 시각이 기록되면 다음 호출부터 대상에서 빠진다
        assertEquals(NOW, target.getReminderSentAt());
    }

    @Test
    void 같은_공연의_대상자는_한_번의_발송_요청으로_묶는다() {
        Performance first = performance(100L, "공연A");
        Performance second = performance(200L, "공연B");
        when(performanceParticipationRepository.findReminderTargets(any(), any(), any(), any()))
                .thenReturn(List.of(
                        participation(1L, first),
                        participation(2L, first),
                        participation(3L, second)));

        service.sendUpcomingReminders(NOW);

        verify(notifyPort, times(2)).notify(any(), any());
        verify(notifyPort).notify(eq(List.of(1L, 2L)), any());
        verify(notifyPort).notify(eq(List.of(3L)), any());
    }

    @Test
    void 대상이_없으면_아무것도_보내지_않는다() {
        PerformanceParticipation notTarget = participation(1L, performance(100L, "공연"));
        when(performanceParticipationRepository.findReminderTargets(any(), any(), any(), any()))
                .thenReturn(List.of());

        service.sendUpcomingReminders(NOW);

        verify(notifyPort, never()).notify(any(), any());
        assertNull(notTarget.getReminderSentAt());
    }

    private PerformanceParticipation participation(Long userId, Performance performance) {
        return PerformanceParticipation.builder()
                .performance(performance)
                .user(User.builder().id(userId).build())
                .build();
    }

    private Performance performance(Long performanceId, String title) {
        return Performance.builder()
                .id(performanceId)
                .band(Band.builder().id(10L).name("밴드")
                        .genres(new HashSet<>(Set.of(Genre.HARD_ROCK)))
                        .regions(new HashSet<>(Set.of(Region.SEOUL)))
                        .build())
                .title(title)
                .genre(Genre.HARD_ROCK)
                .performanceDate(TODAY.plusDays(3))
                .startTime(LocalTime.of(19, 0))
                .region(Region.SEOUL)
                .venue("홍대")
                .description("설명")
                .ticketPrice("10000")
                .ageRating(AgeRating.ALL)
                .status(PerformanceStatus.ACTIVE)
                .build();
    }
}
