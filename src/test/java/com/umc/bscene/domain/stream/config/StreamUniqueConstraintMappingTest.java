package com.umc.bscene.domain.stream.config;

import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.LiveAlarm;
import com.umc.bscene.domain.stream.entity.StreamReplay;
import com.umc.bscene.domain.stream.entity.mapper.StreamMember;
import com.umc.bscene.domain.stream.enums.code.error.StreamErrorCode;
import com.umc.bscene.global.response.code.BaseResponseCode;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

@DisplayName("stream unique 제약 매핑")
class StreamUniqueConstraintMappingTest {

    private static Set<String> declaredConstraintNames() {
        return Stream.of(AudioStream.class, StreamMember.class, StreamReplay.class, LiveAlarm.class)
                .map(entity -> entity.getAnnotation(Table.class))
                .flatMap(table -> Arrays.stream(table.uniqueConstraints()))
                .map(UniqueConstraint::name)
                .collect(Collectors.toSet());
    }

    @Test
    @DisplayName("stream 엔티티의 unique 제약은 모두 이름이 있고, V61 마이그레이션과 같은 이름을 쓴다")
    void everyConstraintIsNamed() {
        assertThat(declaredConstraintNames()).containsExactlyInAnyOrder(
                "uk_audio_stream_path",
                "uk_stream_member_user_stream",
                "uk_stream_member_path",
                "uk_stream_replay_s3_key",
                "uk_live_alarm_stream_user"
        );
    }

    @Test
    @DisplayName("매핑 키는 엔티티에 선언된 제약 이름이고, 서비스의 기존 catch와 같은 에러 코드로 매핑된다")
    void mappingMatchesEntityConstraints() {
        Map<String, BaseResponseCode> codes = new StreamConfig().streamUniqueConstraintMapping().constraintCodes();

        assertThat(declaredConstraintNames()).containsAll(codes.keySet());
        assertThat(codes).containsOnly(
                entry("uk_audio_stream_path", StreamErrorCode.DB_CONSTRAINTS_FAILED),
                entry("uk_stream_member_path", StreamErrorCode.DB_CONSTRAINTS_FAILED),
                entry("uk_stream_member_user_stream", StreamErrorCode.CO_HOST_CONFLICT)
        );
    }
}
