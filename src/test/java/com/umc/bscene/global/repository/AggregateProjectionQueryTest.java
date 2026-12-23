package com.umc.bscene.global.repository;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.dto.BandMemberCount;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.entity.BandMember;
import com.umc.bscene.domain.band.entity.BandMemberProfile;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.repository.BandMemberProfileRepository;
import com.umc.bscene.domain.band.repository.BandMemberRepository;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.follow.dto.BandFollowerCount;
import com.umc.bscene.domain.follow.dto.GenreBandCount;
import com.umc.bscene.domain.follow.entity.Follow;
import com.umc.bscene.domain.follow.repository.FollowRepository;
import com.umc.bscene.domain.performance.dto.PerformanceInterestCount;
import com.umc.bscene.domain.performance.entity.Performance;
import com.umc.bscene.domain.performance.entity.PerformanceInterest;
import com.umc.bscene.domain.performance.enums.AgeRating;
import com.umc.bscene.domain.performance.repository.PerformanceInterestRepository;
import com.umc.bscene.domain.performance.repository.PerformanceRepository;
import com.umc.bscene.domain.post.dto.BandLatestActivity;
import com.umc.bscene.domain.post.entity.Post;
import com.umc.bscene.domain.post.enums.PostType;
import com.umc.bscene.domain.post.repository.PostRepository;
import com.umc.bscene.domain.recommendation.dto.BandExposure;
import com.umc.bscene.domain.recommendation.dto.BandLastInteraction;
import com.umc.bscene.domain.recommendation.entity.BandInteraction;
import com.umc.bscene.domain.recommendation.entity.BandRecommendationLog;
import com.umc.bscene.domain.recommendation.repository.BandInteractionRepository;
import com.umc.bscene.domain.recommendation.repository.BandRecommendationLogRepository;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.global.config.JpaAuditingConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 인덱스 기반 배열 행 대신 record DTO(JPQL constructor expression)로 받도록 바꾼 집계 쿼리 검증.
 * 쿼리 문법(생성자 인자 타입 매칭)은 부트스트랩 시점에, 값 매핑은 실제 H2 조회로 확인한다.
 */
@DataJpaTest
// 기본 내장 DB로 교체하면 test/resources/application.yml의 NON_KEYWORDS=USER 설정이 무시되므로 교체 비활성화
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
@DisplayName("집계 쿼리 DTO projection")
class AggregateProjectionQueryTest {

    @Autowired private UserRepository userRepository;
    @Autowired private BandRepository bandRepository;
    @Autowired private BandMemberRepository bandMemberRepository;
    @Autowired private BandMemberProfileRepository bandMemberProfileRepository;
    @Autowired private FollowRepository followRepository;
    @Autowired private PostRepository postRepository;
    @Autowired private PerformanceRepository performanceRepository;
    @Autowired private PerformanceInterestRepository performanceInterestRepository;
    @Autowired private BandInteractionRepository bandInteractionRepository;
    @Autowired private BandRecommendationLogRepository bandRecommendationLogRepository;

    private User owner;
    private User user1;
    private User user2;
    private User user3;
    private Band bandA;     // ACCEPTED, INDIE
    private Band bandB;     // ACCEPTED, JAZZ
    private Band pendingBand; // PENDING, INDIE

    private int sequence = 0;

    @BeforeEach
    void setUp() {
        owner = saveUser();
        user1 = saveUser();
        user2 = saveUser();
        user3 = saveUser();
        bandA = saveBand("A", Genre.INDIE, BandStatus.ACCEPTED);
        bandB = saveBand("B", Genre.JAZZ, BandStatus.ACCEPTED);
        pendingBand = saveBand("P", Genre.INDIE, BandStatus.PENDING);
    }

    @Test
    @DisplayName("밴드별 멤버 수: 상태별로 집계해 BandMemberCount로 매핑된다")
    void countMembersByBandIdsAndStatus() {
        saveMember(bandA, owner, BandMemberStatus.ACCEPTED);
        saveMember(bandA, user1, BandMemberStatus.ACCEPTED);
        saveMember(bandA, user2, BandMemberStatus.INVITED);
        saveMember(bandB, owner, BandMemberStatus.ACCEPTED);

        List<BandMemberCount> rows = bandMemberRepository.countMembersByBandIdsAndStatus(
                List.of(bandA.getId(), bandB.getId()), BandMemberStatus.ACCEPTED);

        assertThat(rows).containsExactlyInAnyOrder(
                new BandMemberCount(bandA.getId(), 2L),
                new BandMemberCount(bandB.getId(), 1L));
    }

    @Test
    @DisplayName("팔로워 수 집계: 검수 통과 밴드만(전체), 지정 밴드(IN), 최근 신규(since) 각각 BandFollowerCount로 매핑된다")
    void followerCounts() {
        follow(user1, bandA);
        follow(user2, bandA);
        follow(user3, bandA);
        follow(user1, bandB);
        follow(user1, pendingBand);

        assertThat(followRepository.countGroupedByBand()).containsExactlyInAnyOrder(
                new BandFollowerCount(bandA.getId(), 3L),
                new BandFollowerCount(bandB.getId(), 1L));

        assertThat(followRepository.countFollowersByBandIds(
                List.of(bandA.getId(), bandB.getId(), pendingBand.getId()))).containsExactlyInAnyOrder(
                new BandFollowerCount(bandA.getId(), 3L),
                new BandFollowerCount(bandB.getId(), 1L),
                new BandFollowerCount(pendingBand.getId(), 1L));

        List<Long> candidateIds = List.of(bandA.getId(), bandB.getId());
        assertThat(followRepository.countRecentFollowersByBandIdIn(candidateIds, LocalDateTime.now().minusDays(1)))
                .containsExactlyInAnyOrder(
                        new BandFollowerCount(bandA.getId(), 3L),
                        new BandFollowerCount(bandB.getId(), 1L));
        assertThat(followRepository.countRecentFollowersByBandIdIn(candidateIds, LocalDateTime.now().plusDays(1)))
                .isEmpty();
    }

    @Test
    @DisplayName("사용자가 팔로우한 밴드의 장르별 수: Genre enum 그대로 GenreBandCount로 매핑된다")
    void countGroupedByGenre() {
        follow(user1, bandA);
        follow(user1, bandB);
        follow(user1, pendingBand);
        follow(user2, bandB);

        assertThat(followRepository.countGroupedByGenre(user1.getId())).containsExactlyInAnyOrder(
                new GenreBandCount(Genre.INDIE, 2L),
                new GenreBandCount(Genre.JAZZ, 1L));
    }

    @Test
    @DisplayName("밴드별 최근 포스트 작성 시각: MAX(createdAt)이 LocalDateTime으로 매핑되고 포스트 없는 밴드는 빠진다")
    void findLatestActivityAtByBandIds() {
        savePost(bandA);
        savePost(bandA);

        List<BandLatestActivity> rows = postRepository.findLatestActivityAtByBandIds(
                List.of(bandA.getId(), bandB.getId()));

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).bandId()).isEqualTo(bandA.getId());
        assertThat(rows.get(0).latestActivityAt()).isNotNull();
    }

    @Test
    @DisplayName("공연별 관심 등록 수: 전체/지정 공연 집계가 PerformanceInterestCount로 매핑된다")
    void performanceInterestCounts() {
        Performance p1 = savePerformance(bandA, "공연1");
        Performance p2 = savePerformance(bandA, "공연2");
        interest(p1, user1);
        interest(p1, user2);
        interest(p2, user1);

        assertThat(performanceInterestRepository.countGroupedByPerformance()).containsExactlyInAnyOrder(
                new PerformanceInterestCount(p1.getId(), 2L),
                new PerformanceInterestCount(p2.getId(), 1L));

        assertThat(performanceInterestRepository.countGroupedByPerformanceIds(List.of(p2.getId())))
                .containsExactly(new PerformanceInterestCount(p2.getId(), 1L));
    }

    @Test
    @DisplayName("마지막 클릭 시각: 해당 유저의 후보 밴드 행만 BandLastInteraction으로 매핑된다")
    void findLastInteractedAtByUserIdAndBandIdIn() {
        LocalDateTime interactedAt = LocalDateTime.of(2026, 3, 1, 12, 0);
        bandInteractionRepository.save(BandInteraction.builder()
                .user(user1).band(bandA).clickCount(1).lastInteractedAt(interactedAt).build());
        bandInteractionRepository.save(BandInteraction.builder()
                .user(user2).band(bandB).clickCount(1).lastInteractedAt(interactedAt).build());

        List<BandLastInteraction> rows = bandInteractionRepository.findLastInteractedAtByUserIdAndBandIdIn(
                user1.getId(), List.of(bandA.getId(), bandB.getId()));

        assertThat(rows).containsExactly(new BandLastInteraction(bandA.getId(), interactedAt));
    }

    @Test
    @DisplayName("최근 노출 시각: 노출 순번(position) 한도 이내 로그만 BandExposure로 매핑된다")
    void findRecentVisibleExposures() {
        saveExposure(user1, bandA, 1);
        saveExposure(user1, bandA, 10);   // 한도(5) 초과 → 제외
        saveExposure(user2, bandA, 1);    // 다른 유저 → 제외

        List<BandExposure> rows = bandRecommendationLogRepository.findRecentVisibleExposures(
                user1.getId(), List.of(bandA.getId(), bandB.getId()), 5, LocalDateTime.now().minusDays(1));

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).bandId()).isEqualTo(bandA.getId());
        assertThat(rows.get(0).exposedAt()).isNotNull();
    }

    private User saveUser() {
        sequence++;
        return userRepository.save(User.builder()
                .name("유저" + sequence)
                .birthDate(LocalDate.of(2000, 1, 1))
                .gender(Gender.MALE)
                .build());
    }

    private Band saveBand(String name, Genre genre, BandStatus status) {
        return bandRepository.save(Band.builder()
                .owner(owner)
                .name("밴드" + name)
                .genres(Set.of(genre))
                .regions(Set.of(Region.SEOUL))
                .status(status)
                .build());
    }

    private void saveMember(Band band, User user, BandMemberStatus status) {
        BandMemberProfile profile = bandMemberProfileRepository.save(BandMemberProfile.builder()
                .user(user)
                .nickname("프로필" + (++sequence))
                .part(Part.VOCAL)
                .active(true)
                .build());
        bandMemberRepository.save(BandMember.builder()
                .band(band)
                .user(user)
                .bandMemberProfile(profile)
                .status(status)
                .memberType(BandMemberType.MEMBER)
                .build());
    }

    private void follow(User user, Band band) {
        followRepository.save(Follow.builder().user(user).band(band).build());
    }

    private void savePost(Band band) {
        postRepository.save(Post.builder()
                .band(band)
                .type(PostType.TEXT)
                .title("포스트" + (++sequence))
                .build());
    }

    private Performance savePerformance(Band band, String title) {
        return performanceRepository.save(Performance.builder()
                .band(band)
                .title(title)
                .genre(Genre.INDIE)
                .performanceDate(LocalDate.of(2026, 12, 25))
                .startTime(LocalTime.of(19, 0))
                .region(Region.SEOUL)
                .venue("공연장")
                .description("설명")
                .ageRating(AgeRating.ALL)
                .ticketPrice("무료")
                .build());
    }

    private void interest(Performance performance, User user) {
        performanceInterestRepository.save(PerformanceInterest.builder()
                .performance(performance).user(user).build());
    }

    private void saveExposure(User user, Band band, int position) {
        bandRecommendationLogRepository.save(BandRecommendationLog.builder()
                .user(user)
                .band(band)
                .position(position)
                .algorithmVersion("v2")
                .build());
    }
}
