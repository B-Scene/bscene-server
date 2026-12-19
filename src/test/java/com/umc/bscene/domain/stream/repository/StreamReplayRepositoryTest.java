package com.umc.bscene.domain.stream.repository;

import com.umc.bscene.domain.stream.dto.ReplayFirstPostedAt;
import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.StreamReplay;
import com.umc.bscene.domain.stream.enums.ReplayStatus;
import com.umc.bscene.domain.stream.enums.StreamStatus;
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

import java.time.LocalDateTime;
import java.util.List;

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

    private AudioStream saveStream(String path) {
        return saveStream(path, ReplayStatus.NONE);
    }

    private AudioStream saveStream(String path, ReplayStatus replayStatus) {
        return audioStreamRepository.save(AudioStream.builder()
                .broadcasterId(1L)
                .bandId(1L)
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
                    List.of(1L), null, PageRequest.ofSize(10));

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
                    List.of(1L), null, null, PageRequest.ofSize(10));

            assertThat(page)
                    .extracting(StreamReplay::getS3Key)
                    .containsExactly("recordings/ready/a.mp4");
        }
    }
}
