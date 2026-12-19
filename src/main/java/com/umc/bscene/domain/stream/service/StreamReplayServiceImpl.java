package com.umc.bscene.domain.stream.service;

import com.umc.bscene.domain.stream.dto.ReplayDurationSum;
import com.umc.bscene.domain.stream.dto.response.BandInfoForGetLiveResponse;
import com.umc.bscene.domain.stream.dto.response.ReplayResponse;
import com.umc.bscene.domain.stream.dto.response.StreamReplayResponse;
import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.StreamReplay;
import com.umc.bscene.domain.stream.enums.ReplaySort;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.domain.stream.enums.code.error.StreamErrorCode;
import com.umc.bscene.domain.stream.exception.StreamException;
import com.umc.bscene.domain.stream.port.BandMemberPort;
import com.umc.bscene.domain.stream.port.FollowPort;
import com.umc.bscene.domain.stream.repository.AudioStreamRepository;
import com.umc.bscene.domain.stream.repository.StreamReplayRepository;
import com.umc.bscene.global.config.CacheConfig;
import com.umc.bscene.global.response.CursorPage;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

import java.time.Duration;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class StreamReplayServiceImpl implements StreamReplayService {

    // presigned URL 만료 여유분. 실제 만료는 총 재생 길이 + 이 값 (뒷 세그먼트 재생 도중 만료 방지)
    private static final Duration PLAYBACK_URL_EXPIRATION_MARGIN = Duration.ofMinutes(10);

    private final StreamReplayRepository streamReplayRepository;
    private final AudioStreamRepository audioStreamRepository;
    private final RecordingUploadService recordingUploadService;
    private final BandMemberPort bandMemberPort;
    private final FollowPort followPort;
    private final S3Presigner s3Presigner;

    @Value("${object-storage.recording-bucket}")
    private String bucket;

    /*
     * 방송 종료 화면에서 방송자가 "저장" 선택 시 호출.
     * 검증(권한·상태·녹화 파일 존재) 후 세그먼트별 비동기 업로드를 트리거하고 202를 반환.
     * 실패한 업로드는 RecordingUploadSweeper가 pending 키 기반으로 재시도.
     */
    @Override
    @Transactional
    public void requestReplayUpload(Long userId, Long liveId) {
        AudioStream audioStream = audioStreamRepository.findById(liveId)
                .orElseThrow(() -> new StreamException(StreamErrorCode.AUDIO_STREAM_NOT_FOUND));

        if (!audioStream.getBroadcasterId().equals(userId))
            throw new StreamException(StreamErrorCode.FORBIDDEN_REQUEST);

        if (audioStream.getStatus() != StreamStatus.CLOSED)
            throw new StreamException(StreamErrorCode.STREAM_NOT_CLOSED);

        List<Path> segments = recordingUploadService.findSegments(audioStream.getPath());
        if (segments.isEmpty())
            throw new StreamException(StreamErrorCode.RECORDING_NOT_FOUND);

        // 다시보기 상태 NONE → UPLOADING. 업로드 디스패치 전에 걸어 둬야 완료(READY) 전이가 이 갱신 뒤에 온다
        audioStreamRepository.markReplayUploadingIfNone(liveId);

        recordingUploadService.markPending(audioStream.getPath(), segments.size());

        // RecordingUploadService 빈을 통해 호출해야 @Async 프록시가 적용됨 (self-invocation 방지)
        for (Path segment : segments)
            recordingUploadService.uploadAsync(audioStream.getPath(), segment.toString());
    }

    @Override
    @Transactional
    public StreamReplayResponse watchReplay(Long liveId) {

        // 라이브의 전체 세그먼트 (재생 순서). 조회수는 대표(첫) 세그먼트 행에 몰아준다
        // 보관 기간이 지난 다시보기는 조회수를 올리기 전에 없는 다시보기로 응답한다
        // 업로드가 끝난(READY) 라이브만 조회되므로 업로드 중·만료된 다시보기는 REPLAY_NOT_FOUND
        List<StreamReplay> segments = streamReplayRepository.findReadySegments(liveId);
        if (segments.isEmpty() || isExpired(segments))
            throw new StreamException(StreamErrorCode.REPLAY_NOT_FOUND);

        StreamReplay replay = segments.getFirst();

        // 재생 진입 시 +1. 원자적 증가로 lost update 방지
        streamReplayRepository.increaseViewCount(replay.getId());

        AudioStream audioStream = replay.getAudioStream();

        // 밴드 정보. 송출자의 현재 활성 프로필이 아니라 라이브가 확정한 밴드 기준으로 조회
        // (송출자가 팬 모드/타 밴드 프로필로 전환해도 밴드 이름·이미지 유지)
        BandInfoForGetLiveResponse.BandInfo band = bandMemberPort
                .getBandInfoByBandIds(Set.of(audioStream.getBandId()))
                .get(audioStream.getBandId());

        // 재생 URL은 HLS 매니페스트 엔드포인트. 세그먼트가 여러 개여도 플레이어가 이어 재생한다
        int totalDurationSec = segments.stream().mapToInt(StreamReplay::getDurationSec).sum();

        return new StreamReplayResponse(
                audioStream.getTitle(),
                band != null ? band.bandName() : "",
                band != null ? band.bandProfileImageUrl() : "",
                replay.getViewCount() + 1,   // 방금 증가시킨 값을 응답에 반영
                totalDurationSec,
                "/lives/" + liveId + "/replay/playlist"
        );
    }

    /*
     * 다시보기 HLS 매니페스트(m3u8) 생성.
     * 세그먼트별 독립 mp4 파일들을 플레이어가 순서대로 이어 재생하도록 presigned URL을 나열한다.
     * 각 세그먼트가 자체 초기화 파일(init+데이터가 한 파일)이라 세그먼트마다 EXT-X-MAP으로 자기 자신을 지정하고,
     * 파일 간 타임스탬프 불연속을 플레이어에 알리기 위해 EXT-X-DISCONTINUITY로 구분한다.
     */
    @Transactional(readOnly = true)
    public String buildReplayPlaylist(Long liveId) {

        // 상세 조회 이후 만료된 다시보기도 새 재생 URL(presigned)을 발급하지 않는다
        List<StreamReplay> segments = streamReplayRepository.findReadySegments(liveId);
        if (segments.isEmpty() || isExpired(segments))
            throw new StreamException(StreamErrorCode.REPLAY_NOT_FOUND);

        // 뒷 세그먼트는 앞 세그먼트를 다 재생한 뒤에야 요청되므로, 총 재생 길이 + 여유만큼 서명 유지
        int totalDurationSec = segments.stream().mapToInt(StreamReplay::getDurationSec).sum();
        Duration expiration = PLAYBACK_URL_EXPIRATION_MARGIN.plusSeconds(totalDurationSec);

        int targetDuration = Math.max(
                segments.stream().mapToInt(StreamReplay::getDurationSec).max().orElse(1), 1);

        StringBuilder playlist = new StringBuilder();
        playlist.append("#EXTM3U\n")
                .append("#EXT-X-VERSION:7\n")
                .append("#EXT-X-TARGETDURATION:").append(targetDuration).append('\n')
                .append("#EXT-X-PLAYLIST-TYPE:VOD\n");

        for (int i = 0; i < segments.size(); i++) {
            StreamReplay segment = segments.get(i);
            String url = presignGetUrl(segment.getS3Key(), expiration);

            if (i > 0)
                playlist.append("#EXT-X-DISCONTINUITY\n");

            playlist.append("#EXT-X-MAP:URI=\"").append(url).append("\"\n")
                    .append("#EXTINF:").append(segment.getDurationSec()).append(".0,\n")
                    .append(url).append('\n');
        }

        playlist.append("#EXT-X-ENDLIST\n");
        return playlist.toString();
    }

    /*
     * 만료 삭제와 같은 기준으로 보관 기간이 지났는지 판단한다: 라이브의 첫 게시 시각(세그먼트 createdAt 최솟값) + 72시간 <= 지금.
     * 삭제 실패·예약 지연으로 행이 남아 있어도 만료분은 재생하지 않는다
     */
    private boolean isExpired(List<StreamReplay> segments) {
        return segments.stream()
                .map(StreamReplay::getCreatedAt)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .map(firstPostedAt -> ReplayExpirationService.isExpired(firstPostedAt, LocalDateTime.now()))
                .orElse(false);
    }

    private String presignGetUrl(String s3Key, Duration expiration) {
        return s3Presigner.presignGetObject(GetObjectPresignRequest.builder()
                        .signatureDuration(expiration)
                        .getObjectRequest(GetObjectRequest.builder()
                                .bucket(bucket)
                                .key(s3Key)
                                .build())
                        .build())
                .url()
                .toString();
    }

    /*
     * 팔로우 밴드 다시보기 목록 조회 (최신순/인기순, 커서 페이징)
     * 유저별 응답이라 캐싱하지 않음
     */
    @Override
    @Transactional(readOnly = true)
    public CursorPage<ReplayResponse> getFollowingReplays(Long userId, Long cursor, int size, ReplaySort sort) {

        // 인기순은 (viewCount, id) 복합 keyset이 필요해 커서 행의 viewCount를 조회
        // 커서 다시보기가 삭제된 경우 빈 페이지로 종료 (중복 페이지 방지, getUpcomingLives와 동일 정책)
        Long cursorViewCount = null;
        if (cursor != null && sort == ReplaySort.POPULAR) {
            cursorViewCount = streamReplayRepository.findById(cursor)
                    .map(StreamReplay::getViewCount)
                    .orElse(null);

            if (cursorViewCount == null)
                return CursorPage.empty();
        }

        List<Long> bandIds = followPort.getFollowingBandIds(userId);
        if (bandIds.isEmpty())
            return CursorPage.empty();

        // 보관 기간(72시간)이 지난 다시보기는 삭제 전이라도 제외 (만료 삭제와 같은 기준)
        LocalDateTime cutoff = ReplayExpirationService.retentionCutoff(LocalDateTime.now());

        List<StreamReplay> rows = switch (sort) {
            case LATEST -> streamReplayRepository.findReplayPageLatestByBandIds(bandIds, cursor, cutoff, PageRequest.ofSize(size + 1));
            case POPULAR -> streamReplayRepository.findReplayPagePopularByBandIds(bandIds, cursorViewCount, cursor, cutoff, PageRequest.ofSize(size + 1));
        };

        return assemblePage(rows, size);
    }

    // size+1로 조회한 rows를 hasNext 판정·슬라이싱하고 밴드 정보를 붙여 응답으로 조립 (전체/팔로우 탭 공통)
    private CursorPage<ReplayResponse> assemblePage(List<StreamReplay> rows, int size) {
        boolean hasNext = rows.size() > size;
        List<StreamReplay> page = hasNext ? rows.subList(0, size) : rows;
        Long nextCursor = hasNext ? page.getLast().getId() : null;

        // 라이브가 확정한 bandId를 key로 밴드 정보 매핑
        // (송출자 활성 프로필 기준이 아니므로 송출자가 팬 모드/타 밴드 프로필로 전환해도 유지)
        Set<Long> bandIds = page.stream()
                .map(r -> r.getAudioStream().getBandId())
                .collect(Collectors.toSet());

        Map<Long, BandInfoForGetLiveResponse.BandInfo> bandInfoMap = bandIds.isEmpty()
                ? Map.of()
                : bandMemberPort.getBandInfoByBandIds(bandIds);

        // 라이브별 총 재생 길이 매핑. 목록 행은 대표(첫) 세그먼트라, 세그먼트가 여러 개인 라이브는 합산 필요 (watchReplay와 동일 기준)
        Set<Long> audioStreamIds = page.stream()
                .map(r -> r.getAudioStream().getId())
                .collect(Collectors.toSet());

        Map<Long, Integer> durationByAudioStreamId = audioStreamIds.isEmpty()
                ? Map.of()
                : streamReplayRepository.sumDurationSecByAudioStreamIds(audioStreamIds).stream()
                        .collect(Collectors.toMap(
                                ReplayDurationSum::audioStreamId,
                                d -> d.totalDurationSec().intValue()
                        ));

        return CursorPage.of(
                page.stream()
                        .map(r -> {
                            BandInfoForGetLiveResponse.BandInfo band = bandInfoMap.get(r.getAudioStream().getBandId());

                            return new ReplayResponse(
                                    r.getAudioStream().getId(),
                                    r.getAudioStream().getThumbnailImageUrl(),
                                    r.getAudioStream().getTitle(),
                                    band != null ? band.bandName() : "",
                                    r.getViewCount(),
                                    durationByAudioStreamId.getOrDefault(r.getAudioStream().getId(), r.getDurationSec())
                            );
                        })
                        .toList(),
                nextCursor, hasNext
        );
    }

    /*
     * 전체 밴드 다시보기 목록 조회 (최신순/인기순, 커서 페이징)
     * 1페이지만 캐싱: 커서 페이지까지 캐싱하면 Redis 키가 무한히 늘어남 (TTL은 CacheConfig 참고)
     * 다시보기 상태 전이(READY·EXPIRED) 때 캐시를 비우지 않는다. TTL이 15초라 새 다시보기는 최대 15초 늦게 나타나고,
     * 만료된 다시보기는 최대 15초 더 보일 수 있다(재생 시 REPLAY_NOT_FOUND)
     */
    @Override
    @Transactional(readOnly = true)
    @Cacheable(cacheNames = CacheConfig.REPLAY_ALL, key = "'HEAD:' + #sort + ':' + #size",
            condition = "#cursor == null")
    public CursorPage<ReplayResponse> getAllReplays(Long cursor, int size, ReplaySort sort) {

        // 인기순은 (viewCount, id) 복합 keyset이 필요해 커서 행의 viewCount를 조회
        // 커서 다시보기가 삭제된 경우 빈 페이지로 종료 (중복 페이지 방지, getUpcomingLives와 동일 정책)
        Long cursorViewCount = null;
        if (cursor != null && sort == ReplaySort.POPULAR) {
            cursorViewCount = streamReplayRepository.findById(cursor)
                    .map(StreamReplay::getViewCount)
                    .orElse(null);

            if (cursorViewCount == null)
                return CursorPage.empty();
        }

        // 보관 기간(72시간)이 지난 다시보기는 삭제 전이라도 제외 (만료 삭제와 같은 기준)
        LocalDateTime cutoff = ReplayExpirationService.retentionCutoff(LocalDateTime.now());

        List<StreamReplay> rows = switch (sort) {
            case LATEST -> streamReplayRepository.findReplayPageLatest(cursor, cutoff, PageRequest.ofSize(size + 1));
            case POPULAR -> streamReplayRepository.findReplayPagePopular(cursorViewCount, cursor, cutoff, PageRequest.ofSize(size + 1));
        };

        return assemblePage(rows, size);
    }
}
