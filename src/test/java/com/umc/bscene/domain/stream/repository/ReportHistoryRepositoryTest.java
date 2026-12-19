package com.umc.bscene.domain.stream.repository;

import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.mapper.ReportHistory;
import com.umc.bscene.domain.stream.enums.ReportType;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.global.config.JpaAuditingConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
@DisplayName("ReportHistoryRepository")
class ReportHistoryRepositoryTest {

    private static final Long REPORTER_ID = 999L;

    @Autowired private ReportHistoryRepository reportHistoryRepository;
    @Autowired private AudioStreamRepository audioStreamRepository;
    @Autowired private UserRepository userRepository;

    private User saveUser() {
        return userRepository.save(User.builder().name("대상")
                .birthDate(LocalDate.of(2000, 1, 1)).gender(Gender.FEMALE).build());
    }

    private AudioStream saveStream(String path) {
        return audioStreamRepository.save(AudioStream.builder()
                .broadcasterId(1L).bandId(1L).path(path).title("title-" + path)
                .status(StreamStatus.OPEN).build());
    }

    private ReportHistory report(AudioStream stream, User target) {
        return ReportHistory.builder()
                .audioStream(stream)
                .targetUser(target)
                .reporterId(REPORTER_ID)
                .reportType(ReportType.ABUSE)
                .chatMessage("문제 채팅")
                .build();
    }

    @Test
    @DisplayName("같은 라이브에서 같은 신고자가 같은 대상을 다시 저장하면 unique 제약에 걸린다")
    void rejectsDuplicateReport() {
        User target = saveUser();
        AudioStream stream = saveStream("report-dup");
        reportHistoryRepository.saveAndFlush(report(stream, target));

        assertThat(reportHistoryRepository.existsByAudioStream_IdAndTargetUser_IdAndReporterId(
                stream.getId(), target.getId(), REPORTER_ID)).isTrue();
        assertThatThrownBy(() -> reportHistoryRepository.saveAndFlush(report(stream, target)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("다른 라이브라면 같은 대상을 다시 신고할 수 있다")
    void allowsSameTargetInAnotherLive() {
        User target = saveUser();
        reportHistoryRepository.saveAndFlush(report(saveStream("report-a"), target));
        reportHistoryRepository.saveAndFlush(report(saveStream("report-b"), target));

        assertThat(reportHistoryRepository.count()).isEqualTo(2);
    }
}
