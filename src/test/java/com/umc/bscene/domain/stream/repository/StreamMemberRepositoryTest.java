package com.umc.bscene.domain.stream.repository;

import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.mapper.StreamMember;
import com.umc.bscene.domain.stream.enums.StreamMemberStatus;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.global.config.JpaAuditingConfig;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(
        replace = AutoConfigureTestDatabase.Replace.NONE
)
@Import(JpaAuditingConfig.class)
@DisplayName("StreamMemberRepository")
class StreamMemberRepositoryTest {

    // 인원 상한에 포함되는 공동 진행자 상태
    private static final List<StreamMemberStatus> SEAT_STATUSES =
            List.of(StreamMemberStatus.INVITED, StreamMemberStatus.ACCEPTED);

    @Autowired
    private StreamMemberRepository streamMemberRepository;

    @Autowired
    private AudioStreamRepository audioStreamRepository;

    @Autowired
    private EntityManager entityManager;

    private User saveUser(String name) {
        User user = User.builder()
                .name(name)
                .birthDate(LocalDate.of(2000, 1, 1))
                .gender(Gender.MALE)
                .build();
        entityManager.persist(user);
        return user;
    }

    private AudioStream saveStream(Long broadcasterId, String path) {
        return audioStreamRepository.save(AudioStream.builder()
                .broadcasterId(broadcasterId)
                .bandId(1L)
                .path(path)
                .title("title-" + path)
                .status(StreamStatus.OPEN)
                .build());
    }

    private void saveMember(User user, AudioStream stream, StreamMemberStatus status) {
        streamMemberRepository.save(StreamMember.builder()
                .user(user)
                .audioStream(stream)
                .status(status)
                .build());
    }

    @Test
    @DisplayName("countCoHostsByStatuses는 해당 라이브의 지정 상태 행만 세고, 송출자 행·REQUESTED·REJECTED·다른 라이브 행은 세지 않는다")
    void countsOnlyCoHostSeatsOfTheLive() {
        User broadcaster = saveUser("owner");
        AudioStream live = saveStream(broadcaster.getId(), "live");
        AudioStream otherLive = saveStream(broadcaster.getId(), "other");

        saveMember(broadcaster, live, StreamMemberStatus.ACCEPTED);
        saveMember(saveUser("invited"), live, StreamMemberStatus.INVITED);
        saveMember(saveUser("accepted"), live, StreamMemberStatus.ACCEPTED);
        saveMember(saveUser("requested"), live, StreamMemberStatus.REQUESTED);
        saveMember(saveUser("rejected"), live, StreamMemberStatus.REJECTED);
        saveMember(saveUser("otherlive"), otherLive, StreamMemberStatus.ACCEPTED);
        entityManager.flush();

        long count = streamMemberRepository.countCoHostsByStatuses(
                live.getId(), broadcaster.getId(), SEAT_STATUSES);

        assertThat(count).isEqualTo(2);
    }
}
