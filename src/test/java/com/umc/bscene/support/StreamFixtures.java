package com.umc.bscene.support;

import com.umc.bscene.domain.stream.dto.CoHostCandidateInfo;
import com.umc.bscene.domain.stream.dto.ReplayDurationSum;
import com.umc.bscene.domain.stream.dto.response.BandInfoForGetLiveResponse;
import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.StreamReplay;
import com.umc.bscene.domain.stream.entity.mapper.StreamMember;
import com.umc.bscene.domain.stream.enums.StreamMemberStatus;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.enums.UserMode;
import org.springframework.data.redis.core.Cursor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.List;

/**
 * stream 도메인 단위 테스트용 공용 픽스처.
 * stream 엔티티 빌더는 id를 노출하지 않으므로(JPA가 save 시점에 채움), 테스트에서 id가 필요하면
 * {@link #withId(Object, Long)}로 리플렉션 주입한다.
 */
public final class StreamFixtures {

    private StreamFixtures() {
    }

    /** 빌더에 없는 id를 테스트용으로 주입한다. save되지 않은 엔티티에 id가 필요할 때 사용. */
    public static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    public static User user(Long id, UserMode mode) {
        return User.builder()
                .id(id)
                .name("user" + id)
                .birthDate(LocalDate.of(2000, 1, 1))
                .gender(Gender.MALE)
                .currentMode(mode)
                .build();
    }

    public static User bandUser(Long id) {
        return user(id, UserMode.BAND);
    }

    public static User fanUser(Long id) {
        return user(id, UserMode.FAN);
    }

    /** 기본 OPEN 라이브. path는 "path-{id}". coHost 컬렉션은 빈 리스트(빌더 생성 시 null 방지). */
    public static AudioStream stream(Long id, Long broadcasterId, Long bandId, StreamStatus status) {
        return streamWithCoHost(id, broadcasterId, bandId, status, List.of());
    }

    /** 진행자(StreamMember) 행을 지정한 라이브. enterRoom의 밴드 모드 접근 판정 테스트용. */
    public static AudioStream streamWithCoHost(
            Long id, Long broadcasterId, Long bandId, StreamStatus status, List<StreamMember> coHost
    ) {
        return withId(AudioStream.builder()
                .broadcasterId(broadcasterId)
                .bandId(bandId)
                .path("path-" + id)
                .title("title-" + id)
                .description("description-" + id)
                .thumbnailImageUrl("https://cdn.test/thumb-" + id + ".jpg")
                .status(status)
                .coHost(coHost)
                .build(), id);
    }

    public static AudioStream scheduledStream(Long id, Long broadcasterId, Long bandId, LocalDateTime scheduledAt) {
        return withId(AudioStream.builder()
                .broadcasterId(broadcasterId)
                .bandId(bandId)
                .path("path-" + id)
                .title("title-" + id)
                .description("description-" + id)
                .thumbnailImageUrl("https://cdn.test/thumb-" + id + ".jpg")
                .status(StreamStatus.SCHEDULED)
                .scheduledAt(scheduledAt)
                .coHost(List.of())
                .build(), id);
    }

    public static AudioStream closedStream(
            Long id, Long broadcasterId, Long bandId,
            LocalDateTime startedAt, LocalDateTime closedAt, Integer closedViewerCount
    ) {
        return withId(AudioStream.builder()
                .broadcasterId(broadcasterId)
                .bandId(bandId)
                .path("path-" + id)
                .title("title-" + id)
                .status(StreamStatus.CLOSED)
                .startedAt(startedAt)
                .closedAt(closedAt)
                .closedViewerCount(closedViewerCount)
                .coHost(List.of())
                .build(), id);
    }

    public static StreamReplay replay(Long id, AudioStream audioStream, String s3Key, int durationSec, long viewCount) {
        return withId(StreamReplay.builder()
                .audioStream(audioStream)
                .s3Key(s3Key)
                .durationSec(durationSec)
                .viewCount(viewCount)
                .build(), id);
    }

    public static StreamMember member(Long id, User user, AudioStream audioStream, StreamMemberStatus status) {
        return withId(StreamMember.builder()
                .user(user)
                .audioStream(audioStream)
                .status(status)
                .build(), id);
    }

    public static BandInfoForGetLiveResponse bandInfo(Long broadcasterId, String bandName, String profileImageUrl) {
        return new BandInfoForGetLiveResponse(broadcasterId, bandName, profileImageUrl);
    }

    /** bandId 기준 밴드 정보 조회(getBandInfoByBandIds) 스텁용 */
    public static BandInfoForGetLiveResponse.BandInfo bandInfoOf(String bandName, String profileImageUrl) {
        return new BandInfoForGetLiveResponse.BandInfo(bandName, profileImageUrl);
    }

    public static CoHostCandidateInfo candidate(Long userId, Long bandMemberId) {
        return new CoHostCandidateInfo(
                userId, bandMemberId, bandMemberId, "https://cdn.test/p" + userId + ".jpg", "nick" + userId, "기타"
        );
    }

    public static ReplayDurationSum durationSum(Long audioStreamId, long totalDurationSec) {
        return new ReplayDurationSum(audioStreamId, totalDurationSec);
    }

    /**
     * StringRedisTemplate#scan이 반환할 Cursor.
     * <p>
     * Mockito mock이 아니라 실제 구현이다. {@code when(...).thenReturn(redisCursor(...))} 형태로 쓰면
     * 진행 중인 스터빙 도중에 새 mock을 만들게 되어 UnfinishedStubbingException이 나기 때문.
     * 닫혔는지는 {@link FakeCursor#isClosed()}로 확인한다.
     */
    public static FakeCursor redisCursor(String... keys) {
        return new FakeCursor(List.of(keys));
    }

    /** 스캔 결과를 순회하고 close 여부를 노출하는 Cursor 구현. */
    public static final class FakeCursor implements Cursor<String> {

        private final Iterator<String> iterator;
        private long position;
        private boolean closed;

        private FakeCursor(List<String> keys) {
            this.iterator = keys.iterator();
        }

        @Override
        public boolean hasNext() {
            return iterator.hasNext();
        }

        @Override
        public String next() {
            position++;
            return iterator.next();
        }

        @Override
        public void close() {
            this.closed = true;
        }

        @Override
        public CursorId getId() {
            return CursorId.initial();
        }

        @Override
        public long getCursorId() {
            return 0L;
        }

        @Override
        public boolean isClosed() {
            return closed;
        }

        @Override
        public long getPosition() {
            return position;
        }
    }
}
