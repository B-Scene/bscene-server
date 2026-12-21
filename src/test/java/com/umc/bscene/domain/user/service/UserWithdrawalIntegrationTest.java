package com.umc.bscene.domain.user.service;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.auth.event.AuthUserWithdrawalListener;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.entity.BandInviteLink;
import com.umc.bscene.domain.band.entity.BandMember;
import com.umc.bscene.domain.band.entity.BandMemberProfile;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.event.BandUserWithdrawalListener;
import com.umc.bscene.domain.band.port.PostCommentPort;
import com.umc.bscene.domain.band.port.SessionPort;
import com.umc.bscene.domain.band.port.StreamPort;
import com.umc.bscene.domain.band.service.BandVerifyService;
import com.umc.bscene.domain.band.service.BandWithdrawalService;
import com.umc.bscene.domain.chat.entity.ChatRoom;
import com.umc.bscene.domain.chat.enums.ChatContextType;
import com.umc.bscene.domain.chat.event.ChatUserWithdrawalListener;
import com.umc.bscene.domain.follow.entity.Follow;
import com.umc.bscene.domain.follow.event.FollowUserWithdrawalListener;
import com.umc.bscene.domain.notification.event.NotificationUserWithdrawalListener;
import com.umc.bscene.domain.oauth.event.OauthUserWithdrawalListener;
import com.umc.bscene.domain.oauth.service.AppleCredentialService;
import com.umc.bscene.domain.performance.event.PerformanceUserWithdrawalListener;
import com.umc.bscene.domain.post.repository.PostCommentRepository;
import com.umc.bscene.domain.post.event.PostUserWithdrawalListener;
import com.umc.bscene.domain.recommendation.event.RecommendationUserWithdrawalListener;
import com.umc.bscene.domain.search.event.SearchUserWithdrawalListener;
import com.umc.bscene.domain.session.entity.SessionApplication;
import com.umc.bscene.domain.session.entity.SessionApplicationSubmission;
import com.umc.bscene.domain.session.entity.SessionRecruitment;
import com.umc.bscene.domain.session.enums.ApplicationStatus;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.session.enums.SkillLevel;
import com.umc.bscene.domain.session.event.SessionUserWithdrawalListener;
import com.umc.bscene.domain.session.repository.SessionApplicationSubmissionRepository;
import com.umc.bscene.domain.session.repository.SessionRecruitmentRepository;
import com.umc.bscene.domain.stream.entity.AudioStream;
import com.umc.bscene.domain.stream.entity.mapper.StreamMember;
import com.umc.bscene.domain.stream.enums.StreamMemberStatus;
import com.umc.bscene.domain.stream.enums.StreamStatus;
import com.umc.bscene.domain.stream.enums.code.error.StreamErrorCode;
import com.umc.bscene.domain.stream.event.StreamUserWithdrawalListener;
import com.umc.bscene.domain.stream.exception.StreamException;
import com.umc.bscene.domain.user.entity.FanProfile;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.enums.UserStatus;
import com.umc.bscene.global.config.JpaAuditingConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import com.umc.bscene.global.security.oauth.kakao.KakaoUnlinkClient;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import java.util.HashSet;
import java.util.Set;

/**
 * 회원 탈퇴 통합 테스트 (H2).
 * 각 도메인 리스너의 벌크 JPQL(서브쿼리 DELETE, COALESCE UPDATE 등)이 실제 DB에서 실행되고
 * 하나의 트랜잭션 안에서 오너 승계·소속 정리·익명화가 함께 반영되는지 확인한다.
 * 외부 연동(Apple revoke, 검수 삭제 경로, 라이브 이력 조회)은 단위 테스트에서 검증한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        JpaAuditingConfig.class,
        UserWithdrawalIntegrationTest.Collaborators.class,
        UserWithdrawalService.class,
        BandWithdrawalService.class,
        BandUserWithdrawalListener.class,
        StreamUserWithdrawalListener.class,
        PostUserWithdrawalListener.class,
        FollowUserWithdrawalListener.class,
        PerformanceUserWithdrawalListener.class,
        SessionUserWithdrawalListener.class,
        ChatUserWithdrawalListener.class,
        NotificationUserWithdrawalListener.class,
        RecommendationUserWithdrawalListener.class,
        SearchUserWithdrawalListener.class,
        AuthUserWithdrawalListener.class,
        OauthUserWithdrawalListener.class
})
class UserWithdrawalIntegrationTest {

    @TestConfiguration
    static class Collaborators {

        @Bean
        AppleCredentialService appleCredentialService() {
            return mock(AppleCredentialService.class);
        }

        @Bean
        KakaoUnlinkClient kakaoUnlinkClient() {
            return mock(KakaoUnlinkClient.class);
        }

        @Bean
        BandVerifyService bandVerifyService() {
            return mock(BandVerifyService.class);
        }

        @Bean
        StreamPort bandStreamPort() {
            return mock(StreamPort.class);
        }

        // 실제 어댑터로 밴드 명의 댓글 정리·모집 공고 내리기 쿼리까지 실행한다
        @Bean
        PostCommentPort postCommentPort(PostCommentRepository postCommentRepository) {
            return new com.umc.bscene.domain.post.adapter.BandAdapter(postCommentRepository);
        }

        @Bean
        SessionPort bandSessionPort(
                SessionApplicationSubmissionRepository submissionRepository,
                SessionRecruitmentRepository recruitmentRepository
        ) {
            return new com.umc.bscene.domain.session.adapter.BandAdapter(submissionRepository, recruitmentRepository);
        }
    }

    @Autowired
    private UserWithdrawalService userWithdrawalService;

    @Autowired
    private TestEntityManager em;

    private User withdrawing;
    private User successor;
    private User laterMember;
    private User sessionPlayer;
    private User invitee;
    private User otherOwner;

    @BeforeEach
    void setUp() {
        withdrawing = em.persist(user("탈퇴자"));
        successor = em.persist(user("먼저합류"));
        laterMember = em.persist(user("나중합류"));
        sessionPlayer = em.persist(user("세션"));
        invitee = em.persist(user("초대받음"));
        otherOwner = em.persist(user("남의오너"));
    }

    @Test
    @DisplayName("오너 승계·운영 정지·소속 정리·지원·라이브·대화방·익명화가 한 번에 반영된다")
    void withdrawCleansUpEveryDomain() {
        // 정식 멤버가 있는 밴드: 가장 먼저 합류한 정식 멤버가 오너를 넘겨받아야 한다 (세션은 후보가 아니다)
        Band handedOver = em.persist(band("승계밴드", withdrawing));
        membership(handedOver, withdrawing, BandMemberType.MEMBER, BandMemberStatus.ACCEPTED, profile(withdrawing));
        membership(handedOver, sessionPlayer, BandMemberType.SESSION, BandMemberStatus.ACCEPTED, profile(sessionPlayer));
        membership(handedOver, successor, BandMemberType.MEMBER, BandMemberStatus.ACCEPTED, profile(successor));
        membership(handedOver, laterMember, BandMemberType.MEMBER, BandMemberStatus.ACCEPTED, profile(laterMember));

        // 넘겨받을 정식 멤버가 없는 공개 밴드: 기록은 남기고 초대·초대 링크·모집 공고만 정리
        Band frozen = em.persist(band("혼자밴드", withdrawing));
        membership(frozen, withdrawing, BandMemberType.MEMBER, BandMemberStatus.ACCEPTED, profile(withdrawing));
        BandMember remainingSession = membership(
                frozen, sessionPlayer, BandMemberType.SESSION, BandMemberStatus.ACCEPTED, profile(sessionPlayer));
        BandMember pendingInvite = membership(frozen, invitee, BandMemberType.MEMBER, BandMemberStatus.INVITED, null);
        BandInviteLink inviteLink = em.persist(BandInviteLink.builder()
                .band(frozen).memberType(BandMemberType.MEMBER)
                .token(UUID.randomUUID().toString()).expiresAt(LocalDateTime.now().plusDays(7))
                .build());
        SessionRecruitment frozenRecruitment = em.persist(recruitment(frozen));

        // 남의 밴드: 탈퇴자는 일반 정식 멤버
        Band others = em.persist(band("남의밴드", otherOwner));
        membership(others, otherOwner, BandMemberType.MEMBER, BandMemberStatus.ACCEPTED, profile(otherOwner));
        membership(others, withdrawing, BandMemberType.MEMBER, BandMemberStatus.ACCEPTED, profile(withdrawing));
        // 어느 밴드에도 연결되지 않은 남는 멤버 프로필
        BandMemberProfile unusedProfile = profile(withdrawing);

        FanProfile fanProfile = em.persist(FanProfile.builder().user(withdrawing).nickname("탈퇴자닉").build());
        Follow follow = em.persist(Follow.builder().band(others).user(withdrawing).build());

        // 다른 밴드 공고에 낸 진행 중 지원
        SessionRecruitment othersRecruitment = em.persist(recruitment(others));
        SessionApplication application = em.persist(application(withdrawing.getId()));
        SessionApplicationSubmission submission = em.persist(SessionApplicationSubmission.builder()
                .sessionRecruitment(othersRecruitment).sessionApplication(application)
                .status(ApplicationStatus.PENDING).build());

        // 본인이 예약한 라이브(공동 진행 초대 포함) / 남이 예약한 라이브에 잡힌 본인의 공동 진행 행
        AudioStream myReservation = em.persist(stream(withdrawing.getId(), handedOver.getId(), StreamStatus.SCHEDULED));
        em.persist(streamMember(myReservation, withdrawing, StreamMemberStatus.ACCEPTED));
        em.persist(streamMember(myReservation, successor, StreamMemberStatus.INVITED));
        AudioStream othersReservation = em.persist(stream(successor.getId(), handedOver.getId(), StreamStatus.SCHEDULED));
        StreamMember othersHostRow = em.persist(streamMember(othersReservation, successor, StreamMemberStatus.ACCEPTED));
        em.persist(streamMember(othersReservation, withdrawing, StreamMemberStatus.INVITED));

        ChatRoom chatRoom = em.persist(ChatRoom.builder()
                .contextType(ChatContextType.RECRUITMENT)
                .sender(withdrawing).recipient(otherOwner).sessionRecruitment(othersRecruitment)
                .build());

        em.flush();
        em.clear();

        userWithdrawalService.withdraw(withdrawing.getId());

        em.flush();
        em.clear();

        User withdrawn = em.find(User.class, withdrawing.getId());
        assertThat(withdrawn.getStatus()).isEqualTo(UserStatus.DELETED);
        assertThat(withdrawn.getName()).isEqualTo(User.WITHDRAWN_NAME);
        assertThat(withdrawn.getDeletedAt()).isNotNull();
        assertThat(withdrawn.getBirthDate()).isNull();
        assertThat(withdrawn.getGender()).isNull();

        assertThat(em.find(Band.class, handedOver.getId()).getOwner().getId()).isEqualTo(successor.getId());

        Band frozenAfter = em.find(Band.class, frozen.getId());
        assertThat(frozenAfter.getOwner().getId()).isEqualTo(withdrawing.getId());
        assertThat(em.find(BandMember.class, remainingSession.getId())).isNotNull();
        assertThat(em.find(BandMember.class, pendingInvite.getId())).isNull();
        assertThat(em.find(BandInviteLink.class, inviteLink.getId())).isNull();
        assertThat(em.find(SessionRecruitment.class, frozenRecruitment.getSessionRecruitmentId()).getDeletedAt())
                .isNotNull();
        assertThat(em.find(SessionRecruitment.class, othersRecruitment.getSessionRecruitmentId()).getDeletedAt())
                .isNull();

        assertThat(countByUser("BandMember", "user", withdrawing.getId())).isZero();
        assertThat(countByUser("BandMemberProfile", "user", withdrawing.getId())).isZero();
        assertThat(em.find(BandMemberProfile.class, unusedProfile.getId())).isNull();
        assertThat(em.find(FanProfile.class, fanProfile.getId())).isNull();
        assertThat(em.find(Follow.class, follow.getId())).isNull();

        SessionApplication applicationAfter = em.find(SessionApplication.class, application.getSessionApplicationId());
        assertThat(applicationAfter.getDeletedAt()).isNotNull();
        assertThat(applicationAfter.getIsPublic()).isFalse();
        assertThat(applicationAfter.getNickname()).isEqualTo(User.WITHDRAWN_NAME);
        assertThat(em.find(SessionApplicationSubmission.class, submission.getApplicationSubmissionId()).getStatus())
                .isEqualTo(ApplicationStatus.CANCELED);

        assertThat(em.find(AudioStream.class, myReservation.getId()).getStatus()).isEqualTo(StreamStatus.CANCELED);
        assertThat(streamMemberUserIds(myReservation.getId())).isEmpty();
        assertThat(em.find(AudioStream.class, othersReservation.getId()).getStatus()).isEqualTo(StreamStatus.SCHEDULED);
        assertThat(streamMemberUserIds(othersReservation.getId())).containsExactly(othersHostRow.getUser().getId());

        assertThat(em.find(ChatRoom.class, chatRoom.getChatRoomId()).getSenderLeftAt()).isNotNull();
    }

    @Test
    @DisplayName("진행 중인 라이브의 송출자는 탈퇴할 수 없고 아무것도 바뀌지 않는다")
    void broadcastingUserCannotWithdraw() {
        Band band = em.persist(band("라이브밴드", withdrawing));
        membership(band, withdrawing, BandMemberType.MEMBER, BandMemberStatus.ACCEPTED, profile(withdrawing));
        em.persist(stream(withdrawing.getId(), band.getId(), StreamStatus.OPEN));
        em.flush();
        em.clear();

        assertThatThrownBy(() -> userWithdrawalService.withdraw(withdrawing.getId()))
                .isInstanceOf(StreamException.class)
                .extracting("baseResponseCode")
                .isEqualTo(StreamErrorCode.LIVE_IN_PROGRESS_ON_WITHDRAWAL);

        em.clear();
        assertThat(em.find(User.class, withdrawing.getId()).getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(countByUser("BandMember", "user", withdrawing.getId())).isOne();
    }

    private long countByUser(String entity, String userField, Long userId) {
        return em.getEntityManager()
                .createQuery("select count(e) from " + entity + " e where e." + userField + ".id = :userId", Long.class)
                .setParameter("userId", userId)
                .getSingleResult();
    }

    private List<Long> streamMemberUserIds(Long streamId) {
        return em.getEntityManager()
                .createQuery("select sm.user.id from StreamMember sm where sm.audioStream.id = :streamId", Long.class)
                .setParameter("streamId", streamId)
                .getResultList();
    }

    private static User user(String name) {
        return User.builder().name(name).birthDate(LocalDate.of(2000, 1, 1)).gender(Gender.FEMALE).build();
    }

    private static Band band(String name, User owner) {
        return Band.builder()
                .owner(owner).name(name).genres(new HashSet<>(Set.of(Genre.INDIE))).regions(new HashSet<>(Set.of(Region.SEOUL))).status(BandStatus.ACCEPTED)
                .build();
    }

    private BandMemberProfile profile(User user) {
        return em.persist(BandMemberProfile.builder().user(user).nickname(user.getName()).part(Part.GUITAR).build());
    }

    private BandMember membership(
            Band band, User user, BandMemberType type, BandMemberStatus status, BandMemberProfile profile
    ) {
        return em.persist(BandMember.builder()
                .band(band).user(user).memberType(type).status(status).bandMemberProfile(profile)
                .build());
    }

    private static SessionRecruitment recruitment(Band band) {
        return SessionRecruitment.builder()
                .band(band).recruitmentTitle("드럼 모집").summary("요약").qualification("자격")
                .part(Part.DRUM).skillLevel(SkillLevel.INTERMEDIATE).genre(Genre.INDIE).region(Region.SEOUL)
                .deadlineAt(LocalDateTime.now().plusDays(7))
                .build();
    }

    private static SessionApplication application(Long userId) {
        return SessionApplication.builder()
                .userId(userId).nickname("실명스냅샷").title("지원서").purpose("기본")
                .part(Part.DRUM).skillLevel(SkillLevel.INTERMEDIATE).genre(Genre.INDIE).region(Region.SEOUL)
                .build();
    }

    private static AudioStream stream(Long broadcasterId, Long bandId, StreamStatus status) {
        return AudioStream.builder()
                .broadcasterId(broadcasterId).bandId(bandId).path(UUID.randomUUID().toString())
                .title("라이브").status(status).scheduledAt(LocalDateTime.now().plusDays(1))
                .build();
    }

    private static StreamMember streamMember(AudioStream stream, User user, StreamMemberStatus status) {
        return StreamMember.builder().audioStream(stream).user(user).status(status).build();
    }
}
