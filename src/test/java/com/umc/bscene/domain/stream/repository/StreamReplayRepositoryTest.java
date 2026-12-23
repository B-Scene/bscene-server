package com.umc.bscene.domain.stream.repository;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.stream.dto.ReplayFirstPostedAt;
import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.StreamReplay;
import com.umc.bscene.domain.stream.enums.ReplayStatus;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.global.config.JpaAuditingConfig;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@DataJpaTest
@AutoConfigureTestDatabase(
        replace = AutoConfigureTestDatabase.Replace.NONE
)
@Import(JpaAuditingConfig.class)
@DisplayName("StreamReplayRepository")
class StreamReplayRepositoryTest {

    private static final LocalDateTime THRESHOLD = LocalDateTime.of(2026, 11, 22, 12, 0);

    @Autowired
    private StreamReplayRepository streamReplayRepository;

    @Autowired
    private AudioStreamRepository audioStreamRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BandRepository bandRepository;

    private AudioStream saveStream(String path) {
        return saveStream(path, 1L, ReplayStatus.NONE);
    }

    private AudioStream saveStream(String path, ReplayStatus replayStatus) {
        return saveStream(path, 1L, replayStatus);
    }

    private AudioStream saveStream(String path, Long bandId, ReplayStatus replayStatus) {
        return audioStreamRepository.save(AudioStream.builder()
                .broadcasterId(1L)
                .bandId(bandId)
                .path(path)
                .title("title-" + path)
                .status(StreamStatus.CLOSED)
                .replayStatus(replayStatus)
                .build());
    }

    private void saveSegment(AudioStream stream, String s3Key, LocalDateTime createdAt) {
        StreamReplay replay = streamReplayRepository.saveAndFlush(StreamReplay.builder()
                .audioStream(stream)
                .s3Key(s3Key)
                .durationSec(60)
                .viewCount(0L)
                .build());

        // createdAt은 Auditing이 채우고 updatable = false라 엔티티로 바꿀 수 없어 네이티브 쿼리로 덮어쓴다
        entityManager.createNativeQuery(
                        "update stream_replay set created_at = :createdAt where stream_replay_id = :id")
                .setParameter("createdAt", createdAt)
                .setParameter("id", replay.getId())
                .executeUpdate();
    }

    @Nested
    @DisplayName("findFirstPostedAtOnOrBefore")
    class FindFirstPostedAtOnOrBefore {

        @Test
        @DisplayName("라이브별 가장 이른 세그먼트 createdAt을 첫 게시 시각으로, 기준 이하인 라이브만 라이브당 한 건씩 반환한다")
        void returnsEarliestSegmentPerLiveOnOrBeforeThreshold() {
            // 첫 세그먼트가 기준 이전 → 늦게 올라온 세그먼트가 있어도 라이브 전체가 대상
            AudioStream expired = saveStream("expired");
            saveSegment(expired, "recordings/expired/b.mp4", THRESHOLD.plusHours(5));
            saveSegment(expired, "recordings/expired/a.mp4", THRESHOLD.minusHours(2));

            // 첫 세그먼트가 정확히 기준 시각 → 경계 포함
            AudioStream boundary = saveStream("boundary");
            saveSegment(boundary, "recordings/boundary/a.mp4", THRESHOLD);

            // 모든 세그먼트가 기준 이후 → 제외
            AudioStream notYet = saveStream("not-yet");
            saveSegment(notYet, "recordings/not-yet/a.mp4", THRESHOLD.plusMinutes(1));
            saveSegment(notYet, "recordings/not-yet/b.mp4", THRESHOLD.plusMinutes(10));

            List<ReplayFirstPostedAt> result = streamReplayRepository.findFirstPostedAtOnOrBefore(THRESHOLD);

            assertThat(result)
                    .extracting(ReplayFirstPostedAt::audioStreamId, ReplayFirstPostedAt::firstPostedAt)
                    .containsExactlyInAnyOrder(
                            tuple(expired.getId(), THRESHOLD.minusHours(2)),
                            tuple(boundary.getId(), THRESHOLD)
                    );
        }

        @Test
        @DisplayName("다시보기가 없으면 빈 목록을 반환한다")
        void returnsEmptyWhenNoReplays() {
            saveStream("no-replay");

            assertThat(streamReplayRepository.findFirstPostedAtOnOrBefore(THRESHOLD)).isEmpty();
        }
    }

    @Nested
    @DisplayName("findReadySegments")
    class FindReadySegments {

        @Test
        @DisplayName("READY 라이브의 세그먼트를 s3Key 오름차순(재생 순서)으로 반환한다")
        void returnsReadySegmentsInPlaybackOrder() {
            AudioStream ready = saveStream("ready", ReplayStatus.READY);
            saveSegment(ready, "recordings/ready/b.mp4", THRESHOLD);
            saveSegment(ready, "recordings/ready/a.mp4", THRESHOLD);

            assertThat(streamReplayRepository.findReadySegments(ready.getId()))
                    .extracting(StreamReplay::getS3Key)
                    .containsExactly("recordings/ready/a.mp4", "recordings/ready/b.mp4");
        }

        @Test
        @DisplayName("요청 전·업로드 중·만료된 라이브는 세그먼트 행이 있어도 빈 목록을 반환한다")
        void returnsEmptyUnlessReady() {
            for (ReplayStatus status : List.of(ReplayStatus.NONE, ReplayStatus.UPLOADING, ReplayStatus.EXPIRED)) {
                AudioStream stream = saveStream("live-" + status, status);
                saveSegment(stream, "recordings/live-" + status + "/a.mp4", THRESHOLD);

                assertThat(streamReplayRepository.findReadySegments(stream.getId())).isEmpty();
            }
        }
    }

    @Nested
    @DisplayName("다시보기 목록 쿼리의 READY 필터")
    class ReadyFilterOnReplayPage {

        // 보관 기간 안의 세그먼트만 쓰도록 생성 시각(THRESHOLD)보다 앞에 둔다
        private static final LocalDateTime CUTOFF = THRESHOLD.minusHours(1);

        @Test
        @DisplayName("팔로우 탭 최신순은 READY 라이브만, 라이브당 대표(첫) 세그먼트 한 행으로 반환한다")
        void latestByBandIdsReturnsOnlyReadyRepresentatives() {
            AudioStream ready = saveStream("ready", ReplayStatus.READY);
            saveSegment(ready, "recordings/ready/b.mp4", THRESHOLD);
            saveSegment(ready, "recordings/ready/a.mp4", THRESHOLD);

            // 첫 세그먼트만 올라간 업로드 중 라이브는 노출하지 않는다
            AudioStream uploading = saveStream("uploading", ReplayStatus.UPLOADING);
            saveSegment(uploading, "recordings/uploading/a.mp4", THRESHOLD);

            List<StreamReplay> page = streamReplayRepository.findReplayPageLatestByBandIds(
                    List.of(1L), null, CUTOFF, PageRequest.ofSize(10));

            assertThat(page)
                    .extracting(StreamReplay::getS3Key)
                    .containsExactly("recordings/ready/a.mp4");
        }

        @Test
        @DisplayName("팔로우 탭 인기순도 READY 라이브만 반환한다")
        void popularByBandIdsReturnsOnlyReady() {
            AudioStream ready = saveStream("ready", ReplayStatus.READY);
            saveSegment(ready, "recordings/ready/a.mp4", THRESHOLD);

            AudioStream expired = saveStream("expired", ReplayStatus.EXPIRED);
            saveSegment(expired, "recordings/expired/a.mp4", THRESHOLD);

            List<StreamReplay> page = streamReplayRepository.findReplayPagePopularByBandIds(
                    List.of(1L), null, null, CUTOFF, PageRequest.ofSize(10));

            assertThat(page)
                    .extracting(StreamReplay::getS3Key)
                    .containsExactly("recordings/ready/a.mp4");
        }
    }

    /*
     * 목록 쿼리의 보관 기간 컷오프. 만료 삭제와 같은 기준(라이브의 첫 게시 시각 = 세그먼트 createdAt 최솟값)으로,
     * 첫 게시 시각이 컷오프 이하인 라이브는 대표 행(min s3Key)의 createdAt과 관계없이 제외되어야 한다
     */
    @Nested
    @DisplayName("목록 쿼리 보관 기간 컷오프")
    class RetentionCutoff {

        private static final LocalDateTime CUTOFF = THRESHOLD;
        private static final PageRequest PAGE = PageRequest.ofSize(10);

        private AudioStream fresh;

        private Long saveAcceptedBandId() {
            User owner = userRepository.save(User.builder()
                    .name("owner")
                    .birthDate(LocalDate.of(2000, 1, 1))
                    .gender(Gender.MALE)
                    .build());

            return bandRepository.save(Band.builder()
                    .owner(owner)
                    .name("band")
                    .genres(Set.of(Genre.INDIE))
                    .regions(Set.of(Region.SEOUL))
                    .status(BandStatus.ACCEPTED)
                    .build()).getId();
        }

        /** 노출 대상 1건과 만료 대상 3건(완전 만료, 대표 행만 최근, 경계값), 업로드 중 1건을 같은 밴드에 만든다. */
        private Long givenLivesAroundCutoff() {
            Long bandId = saveAcceptedBandId();

            fresh = saveStream("fresh", bandId, ReplayStatus.READY);
            saveSegment(fresh, "recordings/fresh/a.mp4", CUTOFF.plusHours(1));

            AudioStream expired = saveStream("expired", bandId, ReplayStatus.READY);
            saveSegment(expired, "recordings/expired/a.mp4", CUTOFF.minusHours(1));

            // 대표 행(a.mp4)은 컷오프 이후에 생성됐지만, 같은 라이브의 b.mp4가 먼저 게시돼 첫 게시 시각은 컷오프 이전
            AudioStream mixed = saveStream("mixed", bandId, ReplayStatus.READY);
            saveSegment(mixed, "recordings/mixed/a.mp4", CUTOFF.plusHours(5));
            saveSegment(mixed, "recordings/mixed/b.mp4", CUTOFF.minusHours(2));

            // 첫 게시 시각 == 컷오프 → 삭제 예약 시각(firstPostedAt + 72h)과 같은 경계라 만료로 본다
            AudioStream boundary = saveStream("boundary", bandId, ReplayStatus.READY);
            saveSegment(boundary, "recordings/boundary/a.mp4", CUTOFF);

            // 보관 기간 안이어도 업로드가 끝나지 않은(READY 아님) 라이브는 노출되지 않는다
            AudioStream uploading = saveStream("uploading", bandId, ReplayStatus.UPLOADING);
            saveSegment(uploading, "recordings/uploading/a.mp4", CUTOFF.plusHours(1));

            return bandId;
        }

        private List<Long> liveIdsOf(List<StreamReplay> rows) {
            return rows.stream().map(r -> r.getAudioStream().getId()).toList();
        }

        @Test
        @DisplayName("팬 홈 최신 다시보기는 첫 게시 시각이 컷오프 이후인 라이브만 반환한다")
        void latestReplaysExcludeExpiredLives() {
            givenLivesAroundCutoff();

            assertThat(liveIdsOf(streamReplayRepository.findLatestReplays(CUTOFF, PAGE)))
                    .containsExactly(fresh.getId());
        }

        @Test
        @DisplayName("전체 탭 최신순·인기순은 만료된 라이브를 제외한다")
        void allTabPagesExcludeExpiredLives() {
            givenLivesAroundCutoff();

            assertThat(liveIdsOf(streamReplayRepository.findReplayPageLatest(null, CUTOFF, PAGE)))
                    .containsExactly(fresh.getId());
            assertThat(liveIdsOf(streamReplayRepository.findReplayPagePopular(null, null, CUTOFF, PAGE)))
                    .containsExactly(fresh.getId());
        }

        @Test
        @DisplayName("팔로우 탭 최신순·인기순도 만료된 라이브를 제외한다")
        void followingTabPagesExcludeExpiredLives() {
            Long bandId = givenLivesAroundCutoff();

            assertThat(liveIdsOf(streamReplayRepository.findReplayPageLatestByBandIds(
                    List.of(bandId), null, CUTOFF, PAGE)))
                    .containsExactly(fresh.getId());
            assertThat(liveIdsOf(streamReplayRepository.findReplayPagePopularByBandIds(
                    List.of(bandId), null, null, CUTOFF, PAGE)))
                    .containsExactly(fresh.getId());
        }
    }
}
