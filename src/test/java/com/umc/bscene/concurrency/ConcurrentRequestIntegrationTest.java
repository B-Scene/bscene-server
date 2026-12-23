package com.umc.bscene.concurrency;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.dto.request.BandCreateRequest;
import com.umc.bscene.domain.band.dto.response.BandInviteLinkResponse;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.entity.BandInviteLink;
import com.umc.bscene.domain.band.entity.BandMember;
import com.umc.bscene.domain.band.entity.BandMemberProfile;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.policy.BandPermissionPolicy;
import com.umc.bscene.domain.band.port.FollowPort;
import com.umc.bscene.domain.band.port.NotifyPort;
import com.umc.bscene.domain.band.port.PerformancePort;
import com.umc.bscene.domain.band.port.PostCommentPort;
import com.umc.bscene.domain.band.port.StreamPort;
import com.umc.bscene.domain.band.response.code.BandErrorCode;
import com.umc.bscene.domain.band.service.BandInviteLinkService;
import com.umc.bscene.domain.band.service.BandMemberProfileService;
import com.umc.bscene.domain.band.service.BandService;
import com.umc.bscene.domain.band.service.BandVerifyMessenger;
import com.umc.bscene.domain.post.entity.Post;
import com.umc.bscene.domain.post.entity.PostComment;
import com.umc.bscene.domain.post.entity.PostLike;
import com.umc.bscene.domain.post.enums.PostType;
import com.umc.bscene.domain.post.port.BandPort;
import com.umc.bscene.domain.post.port.UserPort;
import com.umc.bscene.domain.post.response.code.PostErrorCode;
import com.umc.bscene.domain.post.service.PostCommentService;
import com.umc.bscene.domain.post.service.PostLikeService;
import com.umc.bscene.domain.post.service.PostService;
import com.umc.bscene.domain.post.dto.request.PostCommentRequest;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.response.code.UserErrorCode;
import com.umc.bscene.domain.user.service.UserWithdrawalService;
import com.umc.bscene.global.config.JpaAuditingConfig;
import com.umc.bscene.global.exception.BaseException;
import com.umc.bscene.global.response.code.BaseResponseCode;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 같은 요청이 동시에 두 번 들어와도 하나만 반영되는지 실제 스레드 두 개로 확인한다 (H2).
 * 요청마다 별도 트랜잭션이 커밋돼야 서로를 볼 수 있으므로 테스트 트랜잭션을 쓰지 않고,
 * 다른 테스트에 데이터가 남지 않도록 이 클래스 전용 인메모리 DB를 쓴다.
 * 잠금·유니크 제약의 세부 동작은 운영 DB(MySQL)와 다를 수 있다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:concurrency;MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000")
@Import({
        JpaAuditingConfig.class,
        ConcurrentRequestIntegrationTest.Collaborators.class,
        BandPermissionPolicy.class,
        BandService.class,
        BandInviteLinkService.class,
        PostService.class,
        PostLikeService.class,
        PostCommentService.class,
        UserWithdrawalService.class
})
class ConcurrentRequestIntegrationTest {

    @TestConfiguration
    static class Collaborators {
        @Bean FollowPort bandFollowPort() { return mock(FollowPort.class); }
        @Bean PerformancePort bandPerformancePort() { return mock(PerformancePort.class); }
        @Bean StreamPort bandStreamPort() { return mock(StreamPort.class); }
        @Bean NotifyPort bandNotifyPort() { return mock(NotifyPort.class); }
        @Bean PostCommentPort bandPostCommentPort() { return mock(PostCommentPort.class); }
        @Bean BandMemberProfileService bandMemberProfileService() { return mock(BandMemberProfileService.class); }
        @Bean BandVerifyMessenger bandVerifyMessenger() { return mock(BandVerifyMessenger.class); }
        @Bean com.umc.bscene.domain.post.port.FollowPort postFollowPort() {
            return mock(com.umc.bscene.domain.post.port.FollowPort.class);
        }
        @Bean com.umc.bscene.domain.post.port.NotifyPort postNotifyPort() {
            return mock(com.umc.bscene.domain.post.port.NotifyPort.class);
        }
        @Bean UserPort postUserPort() { return mock(UserPort.class); }
        @Bean BandPort postBandPort() { return mock(BandPort.class); }
    }

    @Autowired private TransactionTemplate tx;
    @Autowired private EntityManager em;
    @Autowired private BandService bandService;
    @Autowired private BandInviteLinkService bandInviteLinkService;
    @Autowired private PostService postService;
    @Autowired private PostLikeService postLikeService;
    @Autowired private PostCommentService postCommentService;
    @Autowired private UserWithdrawalService userWithdrawalService;

    @Test
    @DisplayName("같은 이름으로 밴드를 동시에 만들면 하나만 만들어지고 나머지는 409")
    void createBandWithSameName() {
        User first = persist(user());
        User second = persist(user());
        BandMemberProfile firstProfile = persist(profile(first));
        BandMemberProfile secondProfile = persist(profile(second));
        String name = "동시밴드-" + UUID.randomUUID();

        List<Outcome> outcomes = runConcurrently(
                () -> bandService.createBand(first.getId(), createRequest(name, firstProfile.getId())),
                () -> bandService.createBand(second.getId(), createRequest(name, secondProfile.getId())));

        assertOneSucceededOtherFailedWith(outcomes, BandErrorCode.DUPLICATE_BAND_NAME);
        assertThat(count("SELECT COUNT(b) FROM Band b WHERE b.name = '" + name + "'")).isEqualTo(1);
    }

    @Test
    @DisplayName("초대 링크를 동시에 발급하면 링크는 하나만 만들어지고 두 요청 모두 같은 링크를 받는다")
    void issueInviteLinkConcurrently() {
        User owner = persist(user());
        Band band = persist(acceptedBand(owner));
        persist(member(band, owner, BandMemberStatus.ACCEPTED));

        List<Outcome> outcomes = runConcurrently(
                () -> bandInviteLinkService.issueInviteLink(owner.getId(), band.getId(), BandMemberType.MEMBER),
                () -> bandInviteLinkService.issueInviteLink(owner.getId(), band.getId(), BandMemberType.MEMBER));

        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome.error()).isNull());
        assertThat(outcomes).extracting(outcome -> ((BandInviteLinkResponse) outcome.result()).token())
                .containsOnly(((BandInviteLinkResponse) outcomes.get(0).result()).token());
        assertThat(count("SELECT COUNT(l) FROM BandInviteLink l WHERE l.band.id = " + band.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 사용자가 초대 링크로 동시에 두 번 들어오면 한 번만 등록되고 나머지는 409")
    void enterInviteLinkConcurrently() {
        User owner = persist(user());
        User invitee = persist(user());
        Band band = persist(acceptedBand(owner));
        persist(member(band, owner, BandMemberStatus.ACCEPTED));
        BandInviteLink link = persist(BandInviteLink.builder()
                .band(band).memberType(BandMemberType.MEMBER)
                .token(UUID.randomUUID().toString()).expiresAt(LocalDateTime.now().plusDays(7))
                .build());

        List<Outcome> outcomes = runConcurrently(
                () -> bandInviteLinkService.enterInviteLink(invitee.getId(), link.getToken()),
                () -> bandInviteLinkService.enterInviteLink(invitee.getId(), link.getToken()));

        assertOneSucceededOtherFailedWith(outcomes, BandErrorCode.ALREADY_BAND_MEMBER);
        assertThat(count("SELECT COUNT(m) FROM BandMember m WHERE m.band.id = " + band.getId()
                + " AND m.user.id = " + invitee.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("같은 게시물에 동시에 좋아요를 두 번 누르면 하나만 반영되고 나머지는 409")
    void likeConcurrently() {
        User owner = persist(user());
        User fan = persist(user());
        Post post = persist(post(persist(acceptedBand(owner))));

        List<Outcome> outcomes = runConcurrently(
                () -> postLikeService.setLike(fan.getId(), post.getId()),
                () -> postLikeService.setLike(fan.getId(), post.getId()));

        assertOneSucceededOtherFailedWith(outcomes, PostErrorCode.ALREADY_LIKED);
        assertThat(count("SELECT COUNT(l) FROM PostLike l WHERE l.post.id = " + post.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("동시에 두 번 탈퇴하면 한 번만 처리되고 나머지는 409")
    void withdrawConcurrently() {
        User user = persist(user());

        List<Outcome> outcomes = runConcurrently(
                () -> { userWithdrawalService.withdraw(user.getId()); return null; },
                () -> { userWithdrawalService.withdraw(user.getId()); return null; });

        assertOneSucceededOtherFailedWith(outcomes, UserErrorCode.ALREADY_WITHDRAWN);
    }

    // 실행 순서가 매번 달라지도록 여러 번 돌린다
    @RepeatedTest(5)
    @DisplayName("게시물 삭제와 댓글 작성이 겹쳐도 500 없이 처리되고 지워진 게시물에 댓글이 남지 않는다")
    void deletePostWhileCommenting() {
        User member = persist(user());
        User fan = persist(user());
        Band band = persist(acceptedBand(member));
        persist(member(band, member, BandMemberStatus.ACCEPTED));
        Post post = persist(post(band));
        persist(PostLike.builder().post(post).user(fan).build());

        List<Outcome> outcomes = runConcurrently(
                () -> { postService.deletePost(member.getId(), post.getId()); return null; },
                () -> postCommentService.createComment(fan.getId(), post.getId(), new PostCommentRequest("댓글")));

        assertThat(outcomes.get(0).error()).as("게시물 삭제는 항상 성공").isNull();
        Throwable commentError = outcomes.get(1).error();
        if (commentError != null) {
            assertThat(commentError).isInstanceOf(BaseException.class);
            assertThat(((BaseException) commentError).getBaseResponseCode()).isEqualTo(PostErrorCode.POST_NOT_FOUND);
        }
        assertThat(count("SELECT COUNT(p) FROM Post p WHERE p.id = " + post.getId())).isZero();
        assertThat(count("SELECT COUNT(c) FROM PostComment c WHERE c.post.id = " + post.getId())).isZero();
        assertThat(count("SELECT COUNT(l) FROM PostLike l WHERE l.post.id = " + post.getId())).isZero();
    }

    // ---------- helpers ----------

    private record Outcome(Object result, Throwable error) {
    }

    private List<Outcome> runConcurrently(Callable<?> first, Callable<?> second) {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (Callable<?> task : List.of(first, second)) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        return new Outcome(task.call(), null);
                    } catch (Throwable e) {
                        return new Outcome(null, e);
                    }
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            executor.shutdownNow();
        }
    }

    private static void assertOneSucceededOtherFailedWith(List<Outcome> outcomes, BaseResponseCode expected) {
        assertThat(outcomes).filteredOn(outcome -> outcome.error() == null).hasSize(1);
        Throwable error = outcomes.stream().map(Outcome::error).filter(e -> e != null).findFirst().orElseThrow();
        assertThat(error).as("예상한 409가 아닌 오류: %s", error).isInstanceOf(BaseException.class);
        assertThat(((BaseException) error).getBaseResponseCode()).isEqualTo(expected);
    }

    private <T> T persist(T entity) {
        return tx.execute(status -> {
            em.persist(entity);
            return entity;
        });
    }

    private long count(String jpql) {
        return tx.execute(status -> em.createQuery(jpql, Long.class).getSingleResult());
    }

    private static User user() {
        return User.builder().name("사용자").birthDate(LocalDate.of(2000, 1, 1)).gender(Gender.FEMALE).build();
    }

    private static BandMemberProfile profile(User user) {
        return BandMemberProfile.builder().user(user).nickname("활동명").part(Part.GUITAR).build();
    }

    private static Band acceptedBand(User owner) {
        return Band.builder()
                .owner(owner).name("밴드-" + UUID.randomUUID())
                .genres(new HashSet<>(Set.of(Genre.INDIE))).regions(new HashSet<>(Set.of(Region.SEOUL)))
                .status(BandStatus.ACCEPTED)
                .build();
    }

    private static BandMember member(Band band, User user, BandMemberStatus status) {
        return BandMember.builder().band(band).user(user).memberType(BandMemberType.MEMBER).status(status).build();
    }

    private static Post post(Band band) {
        return Post.builder().band(band).type(PostType.TEXT).title("글").description("본문").build();
    }

    private static BandCreateRequest createRequest(String name, Long profileId) {
        return new BandCreateRequest(name, List.of(Genre.INDIE), List.of(Region.SEOUL), profileId, null, null, null);
    }
}
