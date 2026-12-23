package com.umc.bscene.domain.recommendation.repository;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.recommendation.entity.BandRecommendationLog;
import com.umc.bscene.domain.recommendation.enums.RecommendationSurface;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.global.config.JpaAuditingConfig;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
// 기본 내장 DB로 교체하면 NON_KEYWORDS=USER 설정이 무시되므로 교체 비활성화
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
@DisplayName("추천 노출 로그 클릭 표시")
class BandRecommendationLogRepositoryTest {

    @Autowired
    private BandRecommendationLogRepository bandRecommendationLogRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private BandRepository bandRepository;
    @Autowired
    private EntityManager entityManager;

    private int sequence = 0;

    @Test
    @DisplayName("요청 ID·사용자·밴드가 모두 맞는 노출 행에만 첫 클릭 시각을 찍는다")
    void marksOnlyMatchingExposure() {
        User user = saveUser();
        User otherUser = saveUser();
        Band band = saveBand(user);
        Band otherBand = saveBand(user);
        BandRecommendationLog target = saveLog(user, band, "req-1");
        BandRecommendationLog sameRequestOtherBand = saveLog(user, otherBand, "req-1");
        BandRecommendationLog otherRequest = saveLog(user, band, "req-2");

        LocalDateTime clickedAt = LocalDateTime.of(2026, 12, 23, 12, 0);
        int updated = bandRecommendationLogRepository.markClicked("req-1", user.getId(), band.getId(), clickedAt);
        // 다른 사용자가 남의 요청 ID를 보내면 갱신되지 않는다
        int forged = bandRecommendationLogRepository.markClicked("req-1", otherUser.getId(), band.getId(), clickedAt);
        entityManager.clear();

        assertThat(updated).isEqualTo(1);
        assertThat(forged).isZero();
        assertThat(reload(target).getClickedAt()).isEqualTo(clickedAt);
        assertThat(reload(sameRequestOtherBand).getClickedAt()).isNull();
        assertThat(reload(otherRequest).getClickedAt()).isNull();
    }

    @Test
    @DisplayName("이미 클릭이 표시된 노출은 다시 눌러도 첫 클릭 시각을 유지한다")
    void keepsFirstClickTime() {
        User user = saveUser();
        Band band = saveBand(user);
        BandRecommendationLog log = saveLog(user, band, "req-1");

        LocalDateTime first = LocalDateTime.of(2026, 12, 23, 12, 0);
        bandRecommendationLogRepository.markClicked("req-1", user.getId(), band.getId(), first);
        int second = bandRecommendationLogRepository.markClicked(
                "req-1", user.getId(), band.getId(), first.plusMinutes(5));
        entityManager.clear();

        assertThat(second).isZero();
        assertThat(reload(log).getClickedAt()).isEqualTo(first);
    }

    private BandRecommendationLog reload(BandRecommendationLog log) {
        return bandRecommendationLogRepository.findById(log.getId()).orElseThrow();
    }

    private BandRecommendationLog saveLog(User user, Band band, String requestId) {
        return bandRecommendationLogRepository.saveAndFlush(BandRecommendationLog.builder()
                .user(user)
                .band(band)
                .position(1)
                .algorithmVersion("rule-v2")
                .requestId(requestId)
                .surface(RecommendationSurface.RECOMMEND_LIST)
                .build());
    }

    private User saveUser() {
        sequence++;
        return userRepository.save(User.builder()
                .name("유저" + sequence)
                .birthDate(LocalDate.of(2000, 1, 1))
                .gender(Gender.MALE)
                .build());
    }

    private Band saveBand(User owner) {
        sequence++;
        return bandRepository.save(Band.builder()
                .owner(owner)
                .name("밴드" + sequence)
                .genres(new HashSet<>(Set.of(Genre.INDIE)))
                .regions(new HashSet<>(Set.of(Region.SEOUL)))
                .build());
    }
}
