package com.umc.bscene.domain.stream.repository;

import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.enums.ReplayStatus;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.global.config.JpaAuditingConfig;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 다시보기 상태 전이 벌크 UPDATE 검증.
 * 업로드 스레드·스위퍼·만료 스케줄러가 경합해도 되돌아가면 안 되는 전이(READY→UPLOADING, EXPIRED→READY)를 막는지 본다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(
        replace = AutoConfigureTestDatabase.Replace.NONE
)
@Import(JpaAuditingConfig.class)
@DisplayName("AudioStreamRepository 다시보기 상태 전이")
class AudioStreamRepositoryReplayStatusTest {

    @Autowired
    private AudioStreamRepository audioStreamRepository;

    @Autowired
    private EntityManager entityManager;

    private Long saveStream(String path, ReplayStatus replayStatus) {
        return audioStreamRepository.saveAndFlush(AudioStream.builder()
                .broadcasterId(1L)
                .bandId(1L)
                .path(path)
                .title("title-" + path)
                .status(StreamStatus.CLOSED)
                .replayStatus(replayStatus)
                .build()).getId();
    }

    // 벌크 UPDATE는 영속성 컨텍스트를 거치지 않으므로 비운 뒤 다시 읽는다
    private ReplayStatus replayStatusOf(Long id) {
        entityManager.clear();
        return audioStreamRepository.findById(id).orElseThrow().getReplayStatus();
    }

    @Test
    @DisplayName("빌더로 만든 라이브의 기본 상태는 NONE이다")
    void defaultsToNone() {
        Long id = audioStreamRepository.saveAndFlush(AudioStream.builder()
                .broadcasterId(1L)
                .bandId(1L)
                .path("default")
                .title("title-default")
                .status(StreamStatus.SCHEDULED)
                .build()).getId();

        assertThat(replayStatusOf(id)).isEqualTo(ReplayStatus.NONE);
    }

    @Test
    @DisplayName("저장 요청 전이는 NONE일 때만 UPLOADING으로 바꾸고, READY·EXPIRED는 되돌리지 않는다")
    void markUploadingOnlyFromNone() {
        Long none = saveStream("none", ReplayStatus.NONE);
        Long uploading = saveStream("uploading", ReplayStatus.UPLOADING);
        Long ready = saveStream("ready", ReplayStatus.READY);
        Long expired = saveStream("expired", ReplayStatus.EXPIRED);

        assertThat(audioStreamRepository.markReplayUploadingIfNone(none)).isEqualTo(1);
        assertThat(audioStreamRepository.markReplayUploadingIfNone(uploading)).isZero();
        assertThat(audioStreamRepository.markReplayUploadingIfNone(ready)).isZero();
        assertThat(audioStreamRepository.markReplayUploadingIfNone(expired)).isZero();

        assertThat(replayStatusOf(none)).isEqualTo(ReplayStatus.UPLOADING);
        assertThat(replayStatusOf(uploading)).isEqualTo(ReplayStatus.UPLOADING);
        assertThat(replayStatusOf(ready)).isEqualTo(ReplayStatus.READY);
        assertThat(replayStatusOf(expired)).isEqualTo(ReplayStatus.EXPIRED);
    }

    @Test
    @DisplayName("완료 전이는 NONE·UPLOADING만 READY로 바꾸고, 이미 READY거나 EXPIRED면 건드리지 않는다")
    void markReadyOnlyFromNoneOrUploading() {
        Long none = saveStream("none", ReplayStatus.NONE);
        Long uploading = saveStream("uploading", ReplayStatus.UPLOADING);
        Long ready = saveStream("ready", ReplayStatus.READY);
        Long expired = saveStream("expired", ReplayStatus.EXPIRED);

        assertThat(audioStreamRepository.markReplayReady(none)).isEqualTo(1);
        assertThat(audioStreamRepository.markReplayReady(uploading)).isEqualTo(1);
        assertThat(audioStreamRepository.markReplayReady(ready)).isZero();
        assertThat(audioStreamRepository.markReplayReady(expired)).isZero();

        assertThat(replayStatusOf(none)).isEqualTo(ReplayStatus.READY);
        assertThat(replayStatusOf(uploading)).isEqualTo(ReplayStatus.READY);
        assertThat(replayStatusOf(ready)).isEqualTo(ReplayStatus.READY);
        assertThat(replayStatusOf(expired)).isEqualTo(ReplayStatus.EXPIRED);
    }

    @Test
    @DisplayName("만료 전이는 업로드 중이던 라이브를 포함해 현재 상태와 무관하게 EXPIRED로 바꾼다")
    void markExpiredFromAnyState() {
        Long uploading = saveStream("uploading", ReplayStatus.UPLOADING);
        Long ready = saveStream("ready", ReplayStatus.READY);

        audioStreamRepository.markReplayExpired(uploading);
        audioStreamRepository.markReplayExpired(ready);

        assertThat(replayStatusOf(uploading)).isEqualTo(ReplayStatus.EXPIRED);
        assertThat(replayStatusOf(ready)).isEqualTo(ReplayStatus.EXPIRED);
    }
}
