package com.umc.bscene.global.media.service;

import com.umc.bscene.global.media.entity.MediaCleanupCandidate;
import com.umc.bscene.global.media.event.MediaReleasedEvent;
import com.umc.bscene.global.media.repository.MediaCleanupCandidateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Pageable;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MediaCleanupServiceTest {

    private static final String BASE = "https://media.example.com";
    private static final String ID = "0f8fad5b-d9cb-469f-a165-70867728950e";
    private static final String KEY = "post/" + ID + ".jpg";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 21, 12, 0);

    private final MediaCleanupCandidateRepository repository = mock(MediaCleanupCandidateRepository.class);
    private final MediaReferenceChecker referenceChecker = mock(MediaReferenceChecker.class);
    private final S3Client s3Client = mock(S3Client.class);
    private MediaCleanupService service;

    @BeforeEach
    void setUp() {
        MediaService mediaService = new MediaService(mock(S3Presigner.class), "media", BASE);
        service = new MediaCleanupService(repository, referenceChecker, mediaService, s3Client, "media");
    }

    @Test
    @DisplayName("업로드 URL로 만든 공개 버킷 파일만 정리 대상으로 본다")
    void objectKeyFilter() {
        assertThat(service.objectKey(BASE + "/" + KEY)).contains(KEY);
        assertThat(service.objectKey(BASE + "/post_thumbnail/" + ID)).contains("post_thumbnail/" + ID);

        assertThat(service.objectKey(null)).isEmpty();
        assertThat(service.objectKey("https://youtube.com/watch?v=1")).isEmpty();
        assertThat(service.objectKey("https://other.example.com/" + KEY)).isEmpty();
        assertThat(service.objectKey(BASE + "/recordings/" + ID + ".mp4")).isEmpty();
        assertThat(service.objectKey(BASE + "/post/seed-image.jpg")).isEmpty();
        assertThat(service.objectKey(BASE + "/post/nested/" + ID + ".jpg")).isEmpty();
    }

    @Test
    @DisplayName("업로드 URL 발급은 24시간 뒤 기한으로, 교체·삭제된 파일은 1시간 뒤 기한으로 기록한다")
    void recordsCandidates() {
        LocalDateTime before = LocalDateTime.now();
        service.trackUpload(BASE + "/" + KEY);
        service.onReleased(new MediaReleasedEvent(List.of(BASE + "/" + KEY, "https://youtube.com/x")));

        ArgumentCaptor<MediaCleanupCandidate> saved = ArgumentCaptor.forClass(MediaCleanupCandidate.class);
        verify(repository, org.mockito.Mockito.times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(MediaCleanupCandidate::getObjectKey).containsOnly(KEY);
        assertThat(saved.getAllValues().get(0).getDueAt()).isAfterOrEqualTo(before.plusHours(24));
        assertThat(saved.getAllValues().get(1).getDueAt())
                .isAfterOrEqualTo(before.plusHours(1)).isBefore(before.plusHours(2));
    }

    @Test
    @DisplayName("ETC 업로드는 어디에 저장되는지 알 수 없어 추적하지 않는다")
    void etcUploadIsNotTracked() {
        service.trackUpload(BASE + "/etc/" + ID + ".png");

        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("스토리지에 이미 없는 파일(404)은 지운 것으로 보고 재시도하지 않는다")
    @SuppressWarnings("unchecked")
    void missingObjectCountsAsDeleted() {
        MediaCleanupCandidate candidate = due(KEY);
        when(s3Client.deleteObject(any(Consumer.class))).thenThrow(
                (Throwable) S3Exception.builder().statusCode(404).message("NoSuchKey").build());

        service.processDue(NOW);

        verify(repository).delete(candidate);
        verify(repository, never()).save(candidate);
        assertThat(candidate.getAttempts()).isZero();
    }

    @Test
    @DisplayName("업로드 기록이 실패해도 업로드 URL 발급은 계속된다")
    void trackFailureDoesNotThrow() {
        when(repository.save(any())).thenThrow(new DataAccessResourceFailureException("db down"));

        assertThatCode(() -> service.trackUpload(BASE + "/" + KEY)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("아직 쓰는 파일은 지우지 않고 후보만 지운다")
    void keepsReferencedFile() {
        MediaCleanupCandidate candidate = due(KEY);
        when(referenceChecker.isReferenced(ID)).thenReturn(true);

        service.processDue(NOW);

        verify(s3Client, never()).deleteObject(any(Consumer.class));
        verify(repository).delete(candidate);
    }

    @Test
    @DisplayName("어디에서도 쓰지 않는 파일은 스토리지에서 지우고 후보도 지운다")
    @SuppressWarnings("unchecked")
    void deletesUnreferencedFile() {
        MediaCleanupCandidate candidate = due(KEY);

        service.processDue(NOW);

        ArgumentCaptor<Consumer<DeleteObjectRequest.Builder>> request = ArgumentCaptor.forClass(Consumer.class);
        verify(s3Client).deleteObject(request.capture());
        DeleteObjectRequest.Builder builder = DeleteObjectRequest.builder();
        request.getValue().accept(builder);
        assertThat(builder.build().bucket()).isEqualTo("media");
        assertThat(builder.build().key()).isEqualTo(KEY);
        verify(repository).delete(candidate);
    }

    @Test
    @DisplayName("스토리지 삭제가 실패하면 기한을 미뤄 다시 시도하고, 5번째 실패에서 포기한다")
    @SuppressWarnings("unchecked")
    void retriesThenGivesUp() {
        MediaCleanupCandidate candidate = due(KEY);
        when(s3Client.deleteObject(any(Consumer.class))).thenThrow(SdkClientException.create("timeout"));

        service.processDue(NOW);
        assertThat(candidate.getAttempts()).isEqualTo(1);
        assertThat(candidate.getDueAt()).isEqualTo(NOW.plusHours(1));
        verify(repository).save(candidate);
        verify(repository, never()).delete(candidate);

        for (int i = 0; i < 3; i++) {
            service.processDue(NOW);
        }
        assertThat(candidate.getAttempts()).isEqualTo(4);
        service.processDue(NOW);
        verify(repository).delete(candidate);
    }

    @Test
    @DisplayName("한 후보에서 오류가 나도 나머지 후보는 계속 처리한다")
    void continuesAfterError() {
        String otherId = "1f8fad5b-d9cb-469f-a165-70867728950e";
        MediaCleanupCandidate broken = new MediaCleanupCandidate(KEY, NOW);
        MediaCleanupCandidate fine = new MediaCleanupCandidate("post/" + otherId + ".png", NOW);
        when(repository.findByDueAtLessThanEqualOrderByDueAtAsc(eq(NOW), any(Pageable.class)))
                .thenReturn(List.of(broken, fine));
        when(referenceChecker.isReferenced(ID)).thenThrow(new DataAccessResourceFailureException("db down"));
        when(referenceChecker.isReferenced(otherId)).thenReturn(true);

        service.processDue(NOW);

        verify(repository).delete(fine);
        verify(repository, never()).delete(broken);
    }

    private MediaCleanupCandidate due(String key) {
        MediaCleanupCandidate candidate = new MediaCleanupCandidate(key, NOW.minusMinutes(1));
        when(repository.findByDueAtLessThanEqualOrderByDueAtAsc(eq(NOW), any(Pageable.class)))
                .thenReturn(List.of(candidate));
        return candidate;
    }
}
