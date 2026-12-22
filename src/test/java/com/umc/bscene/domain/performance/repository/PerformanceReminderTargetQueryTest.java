package com.umc.bscene.domain.performance.repository;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.performance.entity.Performance;
import com.umc.bscene.domain.performance.entity.PerformanceParticipation;
import com.umc.bscene.domain.performance.enums.AgeRating;
import com.umc.bscene.domain.performance.enums.ParticipationStatus;
import com.umc.bscene.domain.performance.enums.PerformanceStatus;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.global.config.JpaAuditingConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 공연 사전 알림 발송 대상 조회(findReminderTargets) 쿼리 검증.
 * 대상 조건 : 지정한 날짜의 공연 + 알림 설정(SCHEDULED) + 아직 알림을 받지 않음 + 발송 시각 이전에 알림을 설정함
 */
@DataJpaTest
// 기본 내장 DB로 교체하면 test/resources/application.yml의 NON_KEYWORDS=USER 설정이 무시되므로 교체 비활성화
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
@DisplayName("공연 사전 알림 발송 대상 조회")
class PerformanceReminderTargetQueryTest {

    private static final LocalDate TARGET_DATE = LocalDate.of(2027, 3, 13);

    @Autowired
    private PerformanceParticipationRepository performanceParticipationRepository;
    @Autowired
    private PerformanceRepository performanceRepository;
    @Autowired
    private BandRepository bandRepository;
    @Autowired
    private UserRepository userRepository;

    private int sequence = 0;

    @Test
    void 지정한_날짜에_열리는_공연의_알림_설정자만_조회한다() {
        PerformanceParticipation target = saveParticipation(savePerformance(TARGET_DATE, PerformanceStatus.ACTIVE));
        saveParticipation(savePerformance(TARGET_DATE.minusDays(1), PerformanceStatus.ACTIVE));
        saveParticipation(savePerformance(TARGET_DATE.plusDays(1), PerformanceStatus.ACTIVE));

        List<PerformanceParticipation> result = findTargets(afterAllSaved());

        assertThat(result).extracting(PerformanceParticipation::getId).containsExactly(target.getId());
    }

    @Test
    void 발송_시각_이후에_알림을_설정한_사람은_조회하지_않는다() {
        saveParticipation(savePerformance(TARGET_DATE, PerformanceStatus.ACTIVE));

        // 알림 설정 시각(createdAt)이 기준 시각보다 늦은 경우 : 기준 시각을 저장 이전으로 준다
        List<PerformanceParticipation> result = findTargets(LocalDateTime.now().minusMinutes(1));

        assertThat(result).isEmpty();
    }

    @Test
    void 이미_알림을_받았거나_참여_완료했거나_삭제된_공연이면_조회하지_않는다() {
        PerformanceParticipation alreadySent = saveParticipation(savePerformance(TARGET_DATE, PerformanceStatus.ACTIVE));
        alreadySent.markReminderSent(LocalDateTime.now());

        PerformanceParticipation completed = saveParticipation(savePerformance(TARGET_DATE, PerformanceStatus.ACTIVE));
        completed.complete();

        saveParticipation(savePerformance(TARGET_DATE, PerformanceStatus.DELETED));
        performanceParticipationRepository.flush();

        List<PerformanceParticipation> result = findTargets(afterAllSaved());

        assertThat(result).isEmpty();
    }

    @Test
    void 같은_공연을_설정한_여러_사람을_모두_조회한다() {
        Performance performance = savePerformance(TARGET_DATE, PerformanceStatus.ACTIVE);
        PerformanceParticipation first = saveParticipation(performance);
        PerformanceParticipation second = saveParticipation(performance);

        List<PerformanceParticipation> result = findTargets(afterAllSaved());

        assertThat(result).extracting(PerformanceParticipation::getId)
                .containsExactly(first.getId(), second.getId());
    }

    private List<PerformanceParticipation> findTargets(LocalDateTime alarmSetBefore) {
        return performanceParticipationRepository.findReminderTargets(
                ParticipationStatus.SCHEDULED, PerformanceStatus.ACTIVE, TARGET_DATE, alarmSetBefore);
    }

    // 방금 저장한 참여 기록이 모두 "발송 시각 이전에 설정한 것"이 되도록 넉넉히 뒤로 잡은 기준 시각
    private LocalDateTime afterAllSaved() {
        return LocalDateTime.now().plusMinutes(1);
    }

    private User saveUser() {
        sequence++;
        return userRepository.save(User.builder()
                .name("유저" + sequence)
                .birthDate(LocalDate.of(2000, 1, 1))
                .gender(Gender.MALE)
                .build());
    }

    private Performance savePerformance(LocalDate date, PerformanceStatus status) {
        sequence++;
        Band band = bandRepository.save(Band.builder()
                .owner(saveUser())
                .name("밴드" + sequence)
                .genres(new HashSet<>(Set.of(Genre.INDIE)))
                .regions(new HashSet<>(Set.of(Region.SEOUL)))
                .build());
        return performanceRepository.save(Performance.builder()
                .band(band)
                .title("공연" + sequence)
                .genre(Genre.INDIE)
                .performanceDate(date)
                .startTime(LocalTime.of(19, 0))
                .region(Region.SEOUL)
                .venue("홍대")
                .description("설명")
                .ticketPrice("10000")
                .ageRating(AgeRating.ALL)
                .status(status)
                .build());
    }

    private PerformanceParticipation saveParticipation(Performance performance) {
        return performanceParticipationRepository.saveAndFlush(PerformanceParticipation.builder()
                .performance(performance)
                .user(saveUser())
                .build());
    }
}
