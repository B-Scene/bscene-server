package com.umc.bscene.domain.search.port;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.performance.entity.Performance;
import com.umc.bscene.domain.performance.enums.AgeRating;
import com.umc.bscene.domain.performance.repository.PerformanceInterestRepository;
import com.umc.bscene.domain.performance.repository.PerformanceRepository;
import com.umc.bscene.domain.post.entity.Post;
import com.umc.bscene.domain.post.enums.PostType;
import com.umc.bscene.domain.post.repository.PostRepository;
import com.umc.bscene.domain.search.dto.index.BandIndexSource;
import com.umc.bscene.domain.search.dto.index.PerformanceIndexSource;
import com.umc.bscene.domain.search.dto.index.PostIndexSource;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.global.config.JpaAuditingConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 검색 전체 재색인 청크 조회 포트 구현체(band·performance·post 도메인 SearchAdapter) 검증 (#303).
 * JPQL constructor expression·keyset 페이징·검수 통과 밴드 필터·태그/첫 이미지 IN 조회를 실제 쿼리로 확인한다.
 */
@DataJpaTest
// 기본 내장 DB로 교체하면 test/resources/application.yml의 NON_KEYWORDS=USER(H2 예약어 User 테이블 허용) 설정이 무시되므로 교체 비활성화
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
@DisplayName("검색 재색인 청크 조회 포트 구현체")
class SearchIndexChunkPortTest {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private BandRepository bandRepository;
    @Autowired
    private PerformanceRepository performanceRepository;
    @Autowired
    private PerformanceInterestRepository performanceInterestRepository;
    @Autowired
    private PostRepository postRepository;
    @Autowired
    private TestEntityManager entityManager;

    // enum 선언 순
    private static final Genre FIRST_GENRE = Genre.INDIE;
    private static final Genre SECOND_GENRE = Genre.HARD_ROCK;

    private BandPort bandPort;
    private PerformancePort performancePort;
    private PostPort postPort;

    private User owner;
    private int sequence = 0;

    @BeforeEach
    void setUp() {
        bandPort = new com.umc.bscene.domain.band.adapter.SearchAdapter(bandRepository);
        performancePort = new com.umc.bscene.domain.performance.adapter.SearchAdapter(
                performanceRepository, performanceInterestRepository);
        postPort = new com.umc.bscene.domain.post.adapter.SearchAdapter(postRepository);

        owner = userRepository.save(User.builder()
                .name("오너")
                .birthDate(LocalDate.of(2000, 1, 1))
                .gender(Gender.MALE)
                .build());
    }

    @Test
    @DisplayName("밴드 : 검수 통과 밴드만 id 오름차순 keyset 청크로 나눠 읽는다")
    void bandChunks() {
        Band first = saveBand(BandStatus.ACCEPTED);
        saveBand(BandStatus.PENDING);
        Band second = saveBand(BandStatus.ACCEPTED);
        Band third = saveBand(BandStatus.ACCEPTED);
        flushAndClear();

        List<BandIndexSource> chunk1 = bandPort.findChunkForIndexing(0L, 2);
        List<BandIndexSource> chunk2 = bandPort.findChunkForIndexing(chunk1.getLast().id(), 2);
        List<BandIndexSource> chunk3 = bandPort.findChunkForIndexing(chunk2.getLast().id(), 2);

        assertThat(chunk1).extracting(BandIndexSource::id).containsExactly(first.getId(), second.getId());
        assertThat(chunk2).extracting(BandIndexSource::id).containsExactly(third.getId());
        assertThat(chunk3).isEmpty();

        BandIndexSource source = chunk1.getFirst();
        assertThat(source.name()).isEqualTo(first.getName());
        assertThat(source.genres()).containsExactly(FIRST_GENRE, SECOND_GENRE);    // enum 선언 순
        assertThat(source.regions()).containsExactly(Region.SEOUL);
        assertThat(source.createdAt()).isNotNull();
    }

    @Test
    @DisplayName("공연 : 검수 통과 밴드의 ACTIVE 공연만 밴드 id·이름과 함께 keyset 청크로 읽는다")
    void performanceChunks() {
        Band accepted = saveBand(BandStatus.ACCEPTED);
        Band pending = saveBand(BandStatus.PENDING);
        Performance first = savePerformance(accepted);
        savePerformance(accepted).delete();
        savePerformance(pending);
        Performance second = savePerformance(accepted);
        flushAndClear();

        List<PerformanceIndexSource> chunk1 = performancePort.findActiveChunkForIndexing(0L, 1);
        List<PerformanceIndexSource> chunk2 = performancePort.findActiveChunkForIndexing(chunk1.getLast().id(), 1);
        List<PerformanceIndexSource> chunk3 = performancePort.findActiveChunkForIndexing(chunk2.getLast().id(), 1);

        assertThat(chunk1).extracting(PerformanceIndexSource::id).containsExactly(first.getId());
        assertThat(chunk2).extracting(PerformanceIndexSource::id).containsExactly(second.getId());
        assertThat(chunk3).isEmpty();

        PerformanceIndexSource source = chunk1.getFirst();
        assertThat(source.bandId()).isEqualTo(accepted.getId());
        assertThat(source.bandName()).isEqualTo(accepted.getName());
        assertThat(source.title()).isEqualTo(first.getTitle());
        assertThat(source.startTime()).isEqualTo(LocalTime.of(19, 0));
    }

    @Test
    @DisplayName("게시물 : 검수 통과 밴드 게시물을 keyset 청크로 읽고 태그와 PHOTO 첫 이미지를 채운다")
    void postChunks() {
        Band accepted = saveBand(BandStatus.ACCEPTED);
        Band pending = saveBand(BandStatus.PENDING);

        Post photo = Post.builder().band(accepted).type(PostType.PHOTO).title("사진").build();
        photo.addMedia("second.jpg", 1);
        photo.addMedia("first.jpg", 0);
        photo.addTag("곡1");
        photo.addTag("곡2");
        postRepository.save(photo);

        Post video = Post.builder().band(accepted).type(PostType.VIDEO).title("영상").thumbnailUrl("thumb.jpg").build();
        video.addMedia("video.mp4", 0);
        postRepository.save(video);

        postRepository.save(Post.builder().band(pending).type(PostType.TEXT).title("검수 중 밴드 글").build());
        Post text = postRepository.save(Post.builder().band(accepted).type(PostType.TEXT).title("글").build());
        flushAndClear();

        List<PostIndexSource> chunk1 = postPort.findChunkForIndexing(0L, 2);
        List<PostIndexSource> chunk2 = postPort.findChunkForIndexing(chunk1.getLast().id(), 2);
        List<PostIndexSource> chunk3 = postPort.findChunkForIndexing(chunk2.getLast().id(), 2);

        assertThat(chunk1).extracting(PostIndexSource::id).containsExactly(photo.getId(), video.getId());
        assertThat(chunk2).extracting(PostIndexSource::id).containsExactly(text.getId());
        assertThat(chunk3).isEmpty();

        PostIndexSource photoSource = chunk1.getFirst();
        assertThat(photoSource.tags()).containsExactly("곡1", "곡2");
        assertThat(photoSource.firstMediaUrl()).isEqualTo("first.jpg");    // sortOrder가 가장 작은 이미지
        assertThat(photoSource.bandId()).isEqualTo(accepted.getId());
        assertThat(photoSource.bandName()).isEqualTo(accepted.getName());
        assertThat(photoSource.bandGenres()).containsExactly(FIRST_GENRE, SECOND_GENRE);
        assertThat(photoSource.bandRegions()).containsExactly(Region.SEOUL);
        assertThat(photoSource.createdAt()).isNotNull();

        PostIndexSource videoSource = chunk1.get(1);
        assertThat(videoSource.thumbnailUrl()).isEqualTo("thumb.jpg");
        assertThat(videoSource.firstMediaUrl()).isNull();    // PHOTO가 아니면 미디어를 조회하지 않는다
        assertThat(videoSource.tags()).isEmpty();
    }

    private Band saveBand(BandStatus status) {
        sequence++;
        return bandRepository.save(Band.builder()
                .owner(owner)
                .name("밴드" + sequence)
                .status(status)
                .genres(Set.of(SECOND_GENRE, FIRST_GENRE))
                .regions(Set.of(Region.SEOUL))
                .build());
    }

    private Performance savePerformance(Band band) {
        sequence++;
        return performanceRepository.save(Performance.builder()
                .band(band)
                .title("공연" + sequence)
                .genre(Genre.ALTERNATIVE_ROCK)
                .performanceDate(LocalDate.of(2026, 12, 25))
                .startTime(LocalTime.of(19, 0))
                .region(Region.SEOUL)
                .venue("롤링홀")
                .description("공연 소개")
                .ageRating(AgeRating.ALL)
                .ticketPrice("무료")
                .build());
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}
