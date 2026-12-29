package com.umc.bscene.domain.session.repository;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.session.entity.SessionApplication;
import com.umc.bscene.domain.session.entity.SessionApplicationSubmission;
import com.umc.bscene.domain.session.entity.SessionRecruitment;
import com.umc.bscene.domain.session.enums.ApplicationStatus;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.session.enums.SkillLevel;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.global.config.JpaAuditingConfig;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:received-retention;MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
class ReceivedRecruitmentRetentionTest {
    @Autowired EntityManager em;
    @Autowired SessionRecruitmentRepository repository;
    Band band;
    SessionApplication application;
    final LocalDateTime now = LocalDateTime.of(2026, 12, 29, 12, 0);

    @BeforeEach void setup() {
        User owner = User.builder().name("owner").build();
        em.persist(owner);
        band = Band.builder().owner(owner).name("retention").status(BandStatus.ACCEPTED).build();
        em.persist(band);
        application = SessionApplication.builder().userId(owner.getId()).nickname("applicant")
                .title("application").purpose("test").part(Part.DRUM).skillLevel(SkillLevel.BEGINNER)
                .genre(Genre.INDIE).region(Region.SEOUL).build();
        em.persist(application);
    }

    @Test void hidesAtExactlySevenDaysWithoutDeletingRecords() {
        var recent = save(now.minusDays(7).plusSeconds(1), ApplicationStatus.PENDING);
        var boundary = save(now.minusDays(7), ApplicationStatus.PENDING);
        var expired = save(now.minusDays(7).minusSeconds(1), ApplicationStatus.ACCEPTED);
        var justClosed = save(now, ApplicationStatus.PENDING);
        em.flush();

        assertThat(repository.findClosedRecruitmentIdsByBandId(
                band.getId(), now, now.minusDays(7), null, PageRequest.of(0, 10)))
                .containsExactly(justClosed.getSessionRecruitmentId(), recent.getSessionRecruitmentId());
        assertThat(em.find(SessionRecruitment.class, boundary.getSessionRecruitmentId())).isNotNull();
        assertThat(em.find(SessionRecruitment.class, expired.getSessionRecruitmentId())).isNotNull();
    }

    @Test void retainsCursorPagingAndExistingCancelledAndDeletedFilters() {
        var first = save(now.minusDays(1), ApplicationStatus.PENDING);
        var second = save(now.minusDays(6), ApplicationStatus.REJECTED);
        save(now.minusDays(8), ApplicationStatus.PENDING);
        save(now.minusHours(1), ApplicationStatus.CANCELED);
        save(now.minusHours(2), ApplicationStatus.PENDING).delete();
        em.flush();
        assertThat(repository.findClosedRecruitmentIdsByBandId(
                band.getId(), now, now.minusDays(7), first.getSessionRecruitmentId(), PageRequest.of(0, 1)))
                .containsExactly(second.getSessionRecruitmentId());
        assertThat(repository.findClosedRecruitmentIdsByBandId(
                band.getId(), now, now.minusDays(7), null, PageRequest.of(0, 10)))
                .containsExactly(first.getSessionRecruitmentId(), second.getSessionRecruitmentId());
    }

    @Test void keepsOpenRecruitmentsIndependentOfRetentionWindow() {
        var open = save(now.plusDays(8), ApplicationStatus.PENDING);
        save(now.minusDays(8), ApplicationStatus.PENDING);
        em.flush();
        assertThat(repository.findOpenRecruitmentIdsByBandId(band.getId(), now, null, PageRequest.of(0, 10)))
                .containsExactly(open.getSessionRecruitmentId());
    }

    private SessionRecruitment save(LocalDateTime deadline, ApplicationStatus status) {
        var recruitment = SessionRecruitment.builder().band(band).recruitmentTitle("title").summary("summary")
                .content("content").part(Part.DRUM).skillLevel(SkillLevel.BEGINNER).genre(Genre.INDIE)
                .region(Region.SEOUL).deadlineAt(deadline).qualification("qualification").build();
        em.persist(recruitment);
        em.persist(SessionApplicationSubmission.builder().sessionRecruitment(recruitment)
                .sessionApplication(application).status(status).build());
        return recruitment;
    }
}
