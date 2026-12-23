package com.umc.bscene.global.media.service;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.entity.BandMember;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.notification.entity.Notification;
import com.umc.bscene.domain.notification.event.NotificationPostDeletedListener;
import com.umc.bscene.domain.post.dto.request.PostUpdateRequest;
import com.umc.bscene.domain.post.entity.Post;
import com.umc.bscene.domain.post.enums.PostType;
import com.umc.bscene.domain.post.port.FollowPort;
import com.umc.bscene.domain.post.port.NotifyPort;
import com.umc.bscene.domain.post.service.PostService;
import com.umc.bscene.domain.session.entity.SessionBasicProfile;
import com.umc.bscene.domain.user.entity.FanProfile;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.global.config.JpaAuditingConfig;
import com.umc.bscene.global.media.entity.MediaCleanupCandidate;
import com.umc.bscene.global.media.repository.MediaCleanupCandidateRepository;
import com.umc.bscene.global.notification.enums.NotificationType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 고아 파일 정리 통합 테스트 (H2).
 * 참조 확인 JPQL이 실제 엔티티에 대해 실행되는지, 게시물 삭제가 같은 트랜잭션에서 삭제 후보와 알림 정리를 남기는지 확인한다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        JpaAuditingConfig.class,
        MediaCleanupIntegrationTest.Collaborators.class,
        MediaReferenceChecker.class,
        PostService.class,
        NotificationPostDeletedListener.class
})
class MediaCleanupIntegrationTest {

    private static final String BASE = "https://media.example.com";

    @TestConfiguration
    static class Collaborators {

        @Bean
        S3Client s3Client() {
            return mock(S3Client.class);
        }

        @Bean
        MediaCleanupService mediaCleanupService(MediaCleanupCandidateRepository repository,
                                                MediaReferenceChecker referenceChecker,
                                                S3Client s3Client) {
            MediaService mediaService = new MediaService(mock(S3Presigner.class), "media", BASE);
            return new MediaCleanupService(repository, referenceChecker, mediaService, s3Client, "media");
        }

        @Bean
        FollowPort postFollowPort() {
            return mock(FollowPort.class);
        }

        @Bean
        NotifyPort postNotifyPort() {
            return mock(NotifyPort.class);
        }
    }

    @Autowired
    private TestEntityManager em;

    @Autowired
    private MediaReferenceChecker referenceChecker;

    @Autowired
    private MediaCleanupService mediaCleanupService;

    @Autowired
    private MediaCleanupCandidateRepository candidateRepository;

    @Autowired
    private PostService postService;

    @Autowired
    private S3Client s3Client;

    @BeforeEach
    void resetStorage() {
        clearInvocations(s3Client);
    }

    @Test
    @DisplayName("파일 주소를 저장하는 모든 컬럼에서 사용 여부를 찾는다")
    void findsReferenceInEveryColumn() {
        User user = em.persist(user());
        String bandImage = UUID.randomUUID().toString();
        String postMedia = UUID.randomUUID().toString();
        String fanImage = UUID.randomUUID().toString();
        String sessionImage = UUID.randomUUID().toString();

        Band band = em.persist(band(user, url("band_profile", bandImage)));
        Post post = Post.builder().band(band).type(PostType.PHOTO).title("t").build();
        post.addMedia(url("post", postMedia), 0);
        em.persist(post);
        em.persist(FanProfile.builder().user(user).nickname("팬").profileImageUrl(url("fan_profile", fanImage)).build());
        em.persist(SessionBasicProfile.builder().user(user).profileImageUrl(url("session_profile", sessionImage)).build());
        em.flush();

        assertThat(referenceChecker.isReferenced(bandImage)).isTrue();
        assertThat(referenceChecker.isReferenced(postMedia)).isTrue();
        assertThat(referenceChecker.isReferenced(fanImage)).isTrue();
        assertThat(referenceChecker.isReferenced(sessionImage)).isTrue();
        // 9개 컬럼 질의가 모두 실행되어야 false가 나온다
        assertThat(referenceChecker.isReferenced(UUID.randomUUID().toString())).isFalse();
    }

    @Test
    @DisplayName("게시물을 지우면 파일은 삭제 후보로, 그 게시물을 가리키는 알림은 함께 지운다")
    @SuppressWarnings("unchecked")
    void deletePostReleasesFilesAndNotifications() {
        User member = em.persist(user());
        Band band = em.persist(band(member, null));
        em.persist(BandMember.builder().band(band).user(member)
                .memberType(BandMemberType.MEMBER).status(BandMemberStatus.ACCEPTED).build());

        String thumbnailId = UUID.randomUUID().toString();
        String mediaId = UUID.randomUUID().toString();
        String sharedId = UUID.randomUUID().toString();
        Post post = Post.builder().band(band).type(PostType.PHOTO).title("삭제될 글")
                .thumbnailUrl(url("post_thumbnail", thumbnailId)).build();
        post.addMedia(url("post", mediaId), 0);
        post.addMedia(url("post", sharedId), 1);
        em.persist(post);
        Post otherPost = em.persist(Post.builder().band(band).type(PostType.PHOTO).title("남는 글").build());
        // 같은 파일을 다른 게시물도 쓰고 있다
        otherPost.addMedia(url("post", sharedId), 0);

        Notification deletedPostAlarm = em.persist(notification(member, NotificationType.POST, post.getId()));
        Notification otherPostAlarm = em.persist(notification(member, NotificationType.POST, otherPost.getId()));
        Notification samePerformanceId = em.persist(notification(member, NotificationType.PERFORMANCE, post.getId()));
        em.flush();

        // DB는 마이크로초까지만 저장하므로 비교 기준은 초 단위로 내린다
        LocalDateTime before = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        postService.deletePost(member.getId(), post.getId());
        em.flush();
        em.clear();

        List<MediaCleanupCandidate> candidates = candidateRepository.findAll();
        assertThat(candidates).extracting(MediaCleanupCandidate::getObjectKey).containsExactlyInAnyOrder(
                "post_thumbnail/" + thumbnailId + ".jpg", "post/" + mediaId + ".jpg", "post/" + sharedId + ".jpg");
        assertThat(candidates).allSatisfy(c -> assertThat(c.getDueAt()).isAfterOrEqualTo(before.plusHours(1)));

        assertThat(em.find(Notification.class, deletedPostAlarm.getId())).isNull();
        assertThat(em.find(Notification.class, otherPostAlarm.getId())).isNotNull();
        assertThat(em.find(Notification.class, samePerformanceId.getId())).isNotNull();

        // 기한이 지나면: 다른 게시물이 쓰는 파일만 남기고 나머지 두 개를 스토리지에서 지운다
        mediaCleanupService.processDue(LocalDateTime.now().plusHours(2));

        verify(s3Client, times(2)).deleteObject(any(Consumer.class));
        assertThat(candidateRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("게시물 수정으로 빠진 사진·썸네일만 삭제 후보가 된다")
    void updatePostReleasesOnlyReplacedFiles() {
        User member = em.persist(user());
        Band band = em.persist(band(member, null));
        em.persist(BandMember.builder().band(band).user(member)
                .memberType(BandMemberType.MEMBER).status(BandMemberStatus.ACCEPTED).build());
        String keptId = UUID.randomUUID().toString();
        String removedId = UUID.randomUUID().toString();
        String oldThumbnailId = UUID.randomUUID().toString();
        Post post = Post.builder().band(band).type(PostType.PHOTO).title("글")
                .thumbnailUrl(url("post_thumbnail", oldThumbnailId)).build();
        post.addMedia(url("post", keptId), 0);
        post.addMedia(url("post", removedId), 1);
        em.persist(post);
        em.flush();

        postService.updatePost(member.getId(), post.getId(), new PostUpdateRequest(
                null, null,
                List.of(url("post", keptId), url("post", UUID.randomUUID().toString())),
                url("post_thumbnail", UUID.randomUUID().toString()),
                null));
        em.flush();

        assertThat(candidateRepository.findAll()).extracting(MediaCleanupCandidate::getObjectKey)
                .containsExactlyInAnyOrder("post/" + removedId + ".jpg", "post_thumbnail/" + oldThumbnailId + ".jpg");
    }

    @Test
    @DisplayName("기한 전인 후보는 건드리지 않는다")
    @SuppressWarnings("unchecked")
    void ignoresCandidatesBeforeDue() {
        mediaCleanupService.trackUpload(url("post", UUID.randomUUID().toString()));
        em.flush();

        mediaCleanupService.processDue(LocalDateTime.now().plusHours(23));

        verify(s3Client, never()).deleteObject(any(Consumer.class));
        assertThat(candidateRepository.findAll()).hasSize(1);
    }

    private static String url(String category, String id) {
        return BASE + "/" + category + "/" + id + ".jpg";
    }

    private static User user() {
        return User.builder().name("사용자").birthDate(LocalDate.of(2000, 1, 1)).gender(Gender.FEMALE).build();
    }

    private static Band band(User owner, String profileImageUrl) {
        return Band.builder()
                .owner(owner).name("밴드-" + UUID.randomUUID()).profileImageUrl(profileImageUrl)
                .genres(new HashSet<>(Set.of(Genre.INDIE))).regions(new HashSet<>(Set.of(Region.SEOUL)))
                .status(BandStatus.ACCEPTED)
                .build();
    }

    private static Notification notification(User user, NotificationType type, Long referenceId) {
        return Notification.builder()
                .user(user).type(type).title("알림").body("본문").referenceId(referenceId)
                .build();
    }
}
