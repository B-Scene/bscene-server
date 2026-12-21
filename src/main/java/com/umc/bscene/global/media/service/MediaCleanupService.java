package com.umc.bscene.global.media.service;

import software.amazon.awssdk.services.s3.model.S3Exception;
import com.umc.bscene.global.media.entity.MediaCleanupCandidate;
import com.umc.bscene.global.media.enums.MediaCategory;
import com.umc.bscene.global.media.event.MediaReleasedEvent;
import com.umc.bscene.global.media.repository.MediaCleanupCandidateRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 고아 파일 정리.
 * - 업로드 URL 발급 시 24시간 뒤를 기한으로 후보 등록 (그때까지 어디에도 연결되지 않으면 삭제)
 * - 게시물 삭제, 사진 교체·삭제 시 1시간 뒤를 기한으로 후보 등록
 * 기한이 지난 후보는 어떤 컬럼에서도 쓰지 않을 때만 스토리지에서 지운다.
 */
@Slf4j
@Service
public class MediaCleanupService {

    static final Duration UNUSED_UPLOAD_GRACE = Duration.ofHours(24);
    static final Duration RELEASED_GRACE = Duration.ofHours(1);
    static final Duration RETRY_DELAY = Duration.ofHours(1);
    static final int MAX_ATTEMPTS = 5;
    static final int BATCH_SIZE = 100;

    // 업로드 URL로 올라온 파일만 정리 대상: {카테고리}/{UUID}{확장자}. 녹화·다시보기 등 다른 객체는 건드리지 않는다
    private static final Set<String> CATEGORY_PREFIXES = Arrays.stream(MediaCategory.values())
            .map(category -> category.name().toLowerCase(Locale.ROOT))
            .collect(Collectors.toUnmodifiableSet());
    // ETC는 어디에 저장되는지 서버가 알 수 없어(예: 쪽지 본문) 미사용 업로드 추적에서 뺀다
    private static final String UNTRACKED_UPLOAD_PREFIX = MediaCategory.ETC.name().toLowerCase(Locale.ROOT) + "/";
    private static final Pattern UUID_PREFIX = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final MediaCleanupCandidateRepository candidateRepository;
    private final MediaReferenceChecker referenceChecker;
    private final MediaService mediaService;
    private final S3Client s3Client;
    private final String bucket;

    public MediaCleanupService(MediaCleanupCandidateRepository candidateRepository,
                               MediaReferenceChecker referenceChecker,
                               MediaService mediaService,
                               S3Client s3Client,
                               @Value("${object-storage.bucket}") String bucket) {
        this.candidateRepository = candidateRepository;
        this.referenceChecker = referenceChecker;
        this.mediaService = mediaService;
        this.s3Client = s3Client;
        this.bucket = bucket;
    }

    // 기록에 실패해도 업로드 URL 발급은 막지 않는다 (최악의 경우 파일 하나가 정리되지 않고 남음)
    public void trackUpload(String fileUrl) {
        try {
            objectKey(fileUrl)
                    .filter(key -> !key.startsWith(UNTRACKED_UPLOAD_PREFIX))
                    .ifPresent(key -> candidateRepository.save(
                            new MediaCleanupCandidate(key, LocalDateTime.now().plus(UNUSED_UPLOAD_GRACE))));
        } catch (RuntimeException e) {
            log.warn("[MEDIA-CLEANUP] 업로드 기록 실패: fileUrl={}", fileUrl, e);
        }
    }

    // 발행한 쪽 트랜잭션 안에서 바로 기록한다 (롤백되면 후보도 남지 않음)
    @EventListener
    public void onReleased(MediaReleasedEvent event) {
        LocalDateTime dueAt = LocalDateTime.now().plus(RELEASED_GRACE);
        for (String fileUrl : event.fileUrls()) {
            objectKey(fileUrl).ifPresent(key -> candidateRepository.save(new MediaCleanupCandidate(key, dueAt)));
        }
    }

    public void processDue(LocalDateTime now) {
        List<MediaCleanupCandidate> due = candidateRepository.findByDueAtLessThanEqualOrderByDueAtAsc(
                now, PageRequest.of(0, BATCH_SIZE));
        for (MediaCleanupCandidate candidate : due) {
            try {
                process(candidate, now);
            } catch (RuntimeException e) {
                log.warn("[MEDIA-CLEANUP] 정리 중 오류, 다음 실행에서 다시 확인합니다: key={}", candidate.getObjectKey(), e);
            }
        }
    }

    private void process(MediaCleanupCandidate candidate, LocalDateTime now) {
        String key = candidate.getObjectKey();
        if (referenceChecker.isReferenced(fileId(key))) {
            candidateRepository.delete(candidate);
            return;
        }
        try {
            s3Client.deleteObject(request -> request.bucket(bucket).key(key));
        } catch (SdkException e) {
            // 업로드 URL만 받고 실제로 올리지 않은 파일: 이미 없는 것이므로 지운 것으로 본다 (OCI는 404를 돌려줄 수 있음)
            if (e instanceof S3Exception s3Exception && s3Exception.statusCode() == 404) {
                candidateRepository.delete(candidate);
                return;
            }
            if (candidate.getAttempts() + 1 >= MAX_ATTEMPTS) {
                log.error("[MEDIA-CLEANUP] 파일 삭제를 포기합니다: key={}, attempts={}", key, candidate.getAttempts() + 1, e);
                candidateRepository.delete(candidate);
            } else {
                log.warn("[MEDIA-CLEANUP] 파일 삭제 실패, 나중에 다시 시도합니다: key={}", key, e);
                candidate.retryAfter(RETRY_DELAY, now);
                candidateRepository.save(candidate);
            }
            return;
        }
        candidateRepository.delete(candidate);
        log.info("[MEDIA-CLEANUP] 사용하지 않는 파일 삭제: key={}", key);
    }

    // 공개 버킷 주소이고 업로드 URL로 만든 키일 때만 정리 대상으로 본다
    Optional<String> objectKey(String fileUrl) {
        if (fileUrl == null || fileUrl.isBlank()) {
            return Optional.empty();
        }
        String key;
        try {
            key = mediaService.objectKey(fileUrl.strip());
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        String[] parts = key.split("/", -1);
        if (parts.length != 2 || !CATEGORY_PREFIXES.contains(parts[0]) || !UUID_PREFIX.matcher(parts[1]).find()) {
            return Optional.empty();
        }
        return Optional.of(key);
    }

    private static String fileId(String key) {
        return key.substring(key.indexOf('/') + 1, key.indexOf('/') + 37);
    }
}
