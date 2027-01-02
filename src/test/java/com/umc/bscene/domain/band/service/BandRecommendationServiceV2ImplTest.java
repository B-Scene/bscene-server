package com.umc.bscene.domain.band.service;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.dto.BandRecommendFilter;
import com.umc.bscene.domain.band.dto.response.BandRecommendItem;
import com.umc.bscene.domain.band.dto.response.BandRecommendResponse;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.band.service.impl.BandRecommendationServiceV2Impl;
import com.umc.bscene.domain.follow.dto.BandFollowerCount;
import com.umc.bscene.domain.follow.repository.FollowRepository;
import com.umc.bscene.domain.performance.repository.PerformanceRepository;
import com.umc.bscene.domain.post.repository.PostRepository;
import com.umc.bscene.domain.recommendation.entity.BandSimilarity;
import com.umc.bscene.domain.recommendation.enums.RecommendationSurface;
import com.umc.bscene.domain.recommendation.event.BandRecommendationExposedEvent;
import com.umc.bscene.domain.recommendation.repository.BandInteractionRepository;
import com.umc.bscene.domain.recommendation.repository.BandRecommendationLogRepository;
import com.umc.bscene.domain.recommendation.repository.BandSimilarityRepository;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.entity.UserGenres;
import com.umc.bscene.domain.user.repository.UserGenresRepository;
import com.umc.bscene.domain.user.repository.UserRegionsRepository;
import com.umc.bscene.domain.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.util.HashSet;

@ExtendWith(MockitoExtension.class)
class BandRecommendationServiceV2ImplTest {

    @Mock
    private BandRepository bandRepository;
    @Mock
    private FollowRepository followRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private UserGenresRepository userGenresRepository;
    @Mock
    private UserRegionsRepository userRegionsRepository;
    @Mock
    private PostRepository postRepository;
    @Mock
    private PerformanceRepository performanceRepository;
    @Mock
    private BandSimilarityRepository bandSimilarityRepository;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private BandInteractionRepository bandInteractionRepository;
    @Mock
    private BandRecommendationLogRepository bandRecommendationLogRepository;

    private BandRecommendationServiceV2Impl service;

    private static final Long USER_ID = 1L;
    private User user;

    @BeforeEach
    void setUp() {
        service = new BandRecommendationServiceV2Impl(
                bandRepository, followRepository, userRepository, userGenresRepository, userRegionsRepository,
                postRepository, performanceRepository, bandSimilarityRepository, eventPublisher,
                bandInteractionRepository, bandRecommendationLogRepository
        );
        user = User.builder().id(USER_ID).build();
        when(userRepository.getReferenceById(USER_ID)).thenReturn(user);
        when(userGenresRepository.findAllByUser(user)).thenReturn(List.of());
        when(userRegionsRepository.findAllByUser(user)).thenReturn(List.of());
        when(followRepository.findBandIdsByUserId(USER_ID)).thenReturn(List.of());
        when(bandInteractionRepository.findByUser_IdOrderByClickCountDesc(any(), any(Pageable.class)))
                .thenReturn(List.of());
    }

    private Band band(Long id, Genre genre, Region region) {
        return Band.builder().id(id).name("밴드" + id).genres(new HashSet<>(Set.of(genre))).regions(new HashSet<>(Set.of(region))).build();
    }

    private BandSimilarity similarity(Band band, Band similarBand, double score) {
        return BandSimilarity.builder().band(band).similarBand(similarBand).score(score).build();
    }

    private void preferGenre(Genre genre) {
        when(userGenresRepository.findAllByUser(user))
                .thenReturn(List.of(UserGenres.builder().genre(genre).build()));
    }

    private void stubEmptyActivityAndPopularity(List<Long> candidateIds) {
        when(postRepository.findBandIdsWithRecentPost(eqIds(candidateIds), any())).thenReturn(List.of());
        when(postRepository.findLatestActivityAtByBandIds(eqIds(candidateIds))).thenReturn(List.of());
        when(performanceRepository.findBandIdsWithRecentPerformance(eqIds(candidateIds), any(), any()))
                .thenReturn(List.of());
        when(followRepository.countFollowersByBandIds(eqIds(candidateIds))).thenReturn(List.of());
        when(followRepository.countRecentFollowersByBandIdIn(eqIds(candidateIds), any())).thenReturn(List.of());
    }

    private List<Long> eqIds(List<Long> ids) {
        return org.mockito.ArgumentMatchers.argThat(arg -> arg != null && Set.copyOf(arg).equals(Set.copyOf(ids)));
    }

    @Test
    void 선호_장르가_일치하는_밴드가_추천되고_이유는_장르일치이다() {
        preferGenre(Genre.HARD_ROCK);
        Band matched = band(10L, Genre.HARD_ROCK, Region.BUSAN);
        when(bandRepository.findByGenreIn(anyCollection())).thenReturn(List.of(matched));
        stubEmptyActivityAndPopularity(List.of(10L));

        BandRecommendResponse response = service.getRecommendedBands(USER_ID, null, null);

        assertEquals(1, response.bands().size());
        BandRecommendItem item = response.bands().get(0);
        assertEquals(10L, item.bandId());
        assertEquals("선호 장르 일치", item.reason());
        assertTrue(item.score() > 0);
    }

    @Test
    void 팔로우한_밴드는_장르가_일치해도_추천_후보에서_제외된다() {
        preferGenre(Genre.HARD_ROCK);
        Band followed = band(10L, Genre.HARD_ROCK, Region.BUSAN);
        Band other = band(20L, Genre.HARD_ROCK, Region.BUSAN);
        when(followRepository.findBandIdsByUserId(USER_ID)).thenReturn(List.of(10L));
        when(bandRepository.findByGenreIn(anyCollection())).thenReturn(List.of(followed, other));
        when(bandSimilarityRepository.findByBandIdIn(anyList())).thenReturn(List.of());
        stubEmptyActivityAndPopularity(List.of(20L));

        BandRecommendResponse response = service.getRecommendedBands(USER_ID, null, null);

        assertEquals(1, response.bands().size());
        assertEquals(20L, response.bands().get(0).bandId());
    }

    @Test
    void 팔로우한_밴드와_유사한_밴드가_추천되고_이유는_팔로우_유사도이다() {
        Band followedBand = band(10L, Genre.HARD_ROCK, Region.SEOUL);
        Band similarBand = band(99L, Genre.INDIE, Region.BUSAN);
        when(followRepository.findBandIdsByUserId(USER_ID)).thenReturn(List.of(10L));
        when(bandSimilarityRepository.findByBandIdIn(anyList()))
                .thenReturn(List.of(similarity(followedBand, similarBand, 0.9)));
        when(bandRepository.findAllByIdInAndStatus(anyCollection(), eq(BandStatus.ACCEPTED))).thenReturn(List.of(similarBand));
        stubEmptyActivityAndPopularity(List.of(99L));

        BandRecommendResponse response = service.getRecommendedBands(USER_ID, null, null);

        assertEquals(1, response.bands().size());
        BandRecommendItem item = response.bands().get(0);
        assertEquals(99L, item.bandId());
        assertEquals("팔로우한 밴드와 유사한 스타일", item.reason());
    }

    @Test
    void 팔로워수가_많은_밴드가_동일조건에서_더_높은_점수를_받는다() {
        preferGenre(Genre.HARD_ROCK);
        Band popular = band(1L, Genre.HARD_ROCK, Region.BUSAN);
        Band normal = band(2L, Genre.HARD_ROCK, Region.BUSAN);
        when(bandRepository.findByGenreIn(anyCollection())).thenReturn(List.of(popular, normal));
        when(postRepository.findBandIdsWithRecentPost(anyList(), any())).thenReturn(List.of());
        when(postRepository.findLatestActivityAtByBandIds(anyList())).thenReturn(List.of());
        when(performanceRepository.findBandIdsWithRecentPerformance(anyList(), any(), any())).thenReturn(List.of());
        when(followRepository.countFollowersByBandIds(anyList()))
                .thenReturn(List.of(new BandFollowerCount(1L, 100L), new BandFollowerCount(2L, 1L)));
        when(followRepository.countRecentFollowersByBandIdIn(anyList(), any()))
                .thenReturn(List.of(new BandFollowerCount(1L, 20L), new BandFollowerCount(2L, 0L)));

        BandRecommendResponse response = service.getRecommendedBands(USER_ID, null, null);

        assertEquals(2, response.bands().size());
        assertEquals(1L, response.bands().get(0).bandId());
        assertEquals(2L, response.bands().get(1).bandId());
        assertTrue(response.bands().get(0).score() > response.bands().get(1).score());
    }

    @Test
    void 커서와_사이즈로_페이지네이션되며_노출_이벤트가_순번과_함께_발행된다() {
        preferGenre(Genre.HARD_ROCK);
        Band b1 = band(1L, Genre.HARD_ROCK, Region.BUSAN);
        Band b2 = band(2L, Genre.HARD_ROCK, Region.BUSAN);
        Band b3 = band(3L, Genre.HARD_ROCK, Region.BUSAN);
        when(bandRepository.findByGenreIn(anyCollection())).thenReturn(List.of(b1, b2, b3));
        stubEmptyActivityAndPopularity(List.of(1L, 2L, 3L));

        BandRecommendResponse firstPage = service.getRecommendedBands(USER_ID, null, 2);

        assertEquals(2, firstPage.bands().size());
        assertTrue(firstPage.hasNext());
        assertEquals(2L, firstPage.nextCursor());

        ArgumentCaptor<BandRecommendationExposedEvent> captor =
                ArgumentCaptor.forClass(BandRecommendationExposedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        BandRecommendationExposedEvent event = captor.getValue();
        assertEquals(USER_ID, event.userId());
        assertEquals(2, event.exposures().size());
        assertEquals(1, event.exposures().get(0).position());
        assertEquals(2, event.exposures().get(1).position());

        BandRecommendResponse secondPage = service.getRecommendedBands(USER_ID, firstPage.nextCursor(), 2);

        assertEquals(1, secondPage.bands().size());
        assertFalse(secondPage.hasNext());
    }

    @Test
    void 선호_장르와_지역이_모두_없고_유사도_시드도_없으면_인기_밴드로_폴백된다() {
        // 온보딩상 장르/지역은 필수 선택이라 실제로는 드물지만, 그래도 신호가 하나도 없을 때
        // 빈 결과 대신 인기 밴드 폴백이 채워져야 한다 (콜드스타트 대응).
        Band popularBand = band(100L, Genre.HARD_ROCK, Region.SEOUL);
        when(followRepository.findTopFollowedBandIds(any(Pageable.class))).thenReturn(List.of(100L));
        when(bandRepository.findAllByIdInAndStatus(anyCollection(), eq(BandStatus.ACCEPTED))).thenReturn(List.of(popularBand));
        when(bandRepository.findAllByOrderByCreatedAtDesc(any(Pageable.class))).thenReturn(List.of());
        stubEmptyActivityAndPopularity(List.of(100L));

        BandRecommendResponse response = service.getRecommendedBands(USER_ID, null, null);

        assertEquals(1, response.bands().size());
        assertEquals(100L, response.bands().get(0).bandId());
        assertEquals("요즘 인기있는 밴드", response.bands().get(0).reason());
        assertFalse(response.hasNext());
        assertTrue(response.fallback());
    }

    @Test
    void 취향_후보로_채운_응답은_fallback이_false이다() {
        preferGenre(Genre.HARD_ROCK);
        when(bandRepository.findByGenreIn(anyCollection())).thenReturn(List.of(band(10L, Genre.HARD_ROCK, Region.BUSAN)));
        stubEmptyActivityAndPopularity(List.of(10L));

        BandRecommendResponse response = service.getRecommendedBands(USER_ID, null, null);

        assertFalse(response.fallback());
    }

    @Test
    void 추천_요청_ID는_응답과_노출_이벤트에_같은_값으로_담기고_페이지마다_새로_발급된다() {
        preferGenre(Genre.HARD_ROCK);
        Band b1 = band(1L, Genre.HARD_ROCK, Region.BUSAN);
        Band b2 = band(2L, Genre.HARD_ROCK, Region.BUSAN);
        Band b3 = band(3L, Genre.HARD_ROCK, Region.BUSAN);
        when(bandRepository.findByGenreIn(anyCollection())).thenReturn(List.of(b1, b2, b3));
        stubEmptyActivityAndPopularity(List.of(1L, 2L, 3L));

        BandRecommendResponse firstPage = service.getRecommendedBands(USER_ID, null, 2);
        BandRecommendResponse secondPage = service.getRecommendedBands(USER_ID, firstPage.nextCursor(), 2);

        ArgumentCaptor<BandRecommendationExposedEvent> captor =
                ArgumentCaptor.forClass(BandRecommendationExposedEvent.class);
        verify(eventPublisher, times(2)).publishEvent(captor.capture());
        List<BandRecommendationExposedEvent> events = captor.getAllValues();

        assertNotNull(firstPage.recommendationRequestId());
        assertEquals(firstPage.recommendationRequestId(), events.get(0).requestId());
        assertEquals(secondPage.recommendationRequestId(), events.get(1).requestId());
        assertNotEquals(firstPage.recommendationRequestId(), secondPage.recommendationRequestId());
        // 화면 지정 없는 호출은 추천 목록 노출로 기록
        assertEquals(RecommendationSurface.RECOMMEND_LIST, events.get(0).surface());
    }

    @Test
    void 팬홈_호출은_노출_이벤트에_팬홈으로_기록된다() {
        preferGenre(Genre.HARD_ROCK);
        when(bandRepository.findByGenreIn(anyCollection())).thenReturn(List.of(band(10L, Genre.HARD_ROCK, Region.BUSAN)));
        stubEmptyActivityAndPopularity(List.of(10L));

        service.getRecommendedBands(USER_ID, null, 5, true, RecommendationSurface.FAN_HOME);

        ArgumentCaptor<BandRecommendationExposedEvent> captor =
                ArgumentCaptor.forClass(BandRecommendationExposedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertEquals(RecommendationSurface.FAN_HOME, captor.getValue().surface());
    }

    private BandRecommendResponse recommendWithFilter(Long cursor, Integer size, List<Genre> genres, List<Region> regions) {
        return service.getRecommendedBands(USER_ID, cursor, size, true,
                RecommendationSurface.RECOMMEND_LIST, BandRecommendFilter.of(genres, regions));
    }

    private List<Long> bandIds(BandRecommendResponse response) {
        return response.bands().stream().map(BandRecommendItem::bandId).toList();
    }

    @Test
    void 장르를_복수_선택하면_선호와_무관하게_선택한_장르로_후보를_조회한다() {
        preferGenre(Genre.HARD_ROCK);
        when(bandRepository.findByGenreIn(Set.of(Genre.JAZZ, Genre.INDIE))).thenReturn(List.of(
                band(1L, Genre.JAZZ, Region.BUSAN), band(2L, Genre.INDIE, Region.SEOUL)));
        stubEmptyActivityAndPopularity(List.of(1L, 2L));

        BandRecommendResponse response = recommendWithFilter(null, null, List.of(Genre.JAZZ, Genre.INDIE), null);

        assertEquals(Set.of(1L, 2L), Set.copyOf(bandIds(response)));
        assertEquals("선택한 조건에 맞는 밴드", response.bands().get(0).reason());
        assertFalse(response.fallback());
    }

    @Test
    void 장르와_지역_필터를_함께_쓰면_둘_다_만족하는_밴드만_남는다() {
        when(bandRepository.findByGenreIn(Set.of(Genre.JAZZ))).thenReturn(List.of(
                band(1L, Genre.JAZZ, Region.BUSAN),
                band(2L, Genre.JAZZ, Region.SEOUL),
                band(3L, Genre.JAZZ, Region.DAEGU)));
        stubEmptyActivityAndPopularity(List.of(1L, 2L));

        BandRecommendResponse response =
                recommendWithFilter(null, null, List.of(Genre.JAZZ), List.of(Region.SEOUL, Region.BUSAN));

        assertEquals(Set.of(1L, 2L), Set.copyOf(bandIds(response)));
    }

    @Test
    void 지역만_필터해도_선호_장르가_일치하는_밴드가_상위에_온다() {
        preferGenre(Genre.HARD_ROCK);
        when(bandRepository.findByRegionIn(Set.of(Region.SEOUL))).thenReturn(List.of(
                band(1L, Genre.JAZZ, Region.SEOUL), band(2L, Genre.HARD_ROCK, Region.SEOUL)));
        stubEmptyActivityAndPopularity(List.of(1L, 2L));

        BandRecommendResponse firstPage = recommendWithFilter(null, 1, null, List.of(Region.SEOUL));
        BandRecommendResponse secondPage = recommendWithFilter(firstPage.nextCursor(), 1, null, List.of(Region.SEOUL));

        assertEquals(List.of(2L), bandIds(firstPage));
        assertEquals("선호 장르 일치", firstPage.bands().get(0).reason());
        assertEquals(List.of(1L), bandIds(secondPage));
        assertFalse(secondPage.hasNext());
    }

    @Test
    void 필터_결과가_없으면_인기_밴드로_채우지_않고_빈_목록을_반환한다() {
        when(bandRepository.findByGenreIn(Set.of(Genre.JAZZ))).thenReturn(List.of());

        BandRecommendResponse response = recommendWithFilter(null, null, List.of(Genre.JAZZ), List.of());

        assertTrue(response.bands().isEmpty());
        assertFalse(response.fallback());
        verify(followRepository, org.mockito.Mockito.never()).findTopFollowedBandIds(any());
    }

    @Test
    void 필터를_써도_팔로우한_밴드는_제외된다() {
        when(followRepository.findBandIdsByUserId(USER_ID)).thenReturn(List.of(1L));
        when(bandSimilarityRepository.findByBandIdIn(anyList())).thenReturn(List.of());
        when(bandRepository.findByGenreIn(Set.of(Genre.JAZZ))).thenReturn(List.of(
                band(1L, Genre.JAZZ, Region.BUSAN), band(2L, Genre.JAZZ, Region.BUSAN)));
        stubEmptyActivityAndPopularity(List.of(2L));

        assertEquals(List.of(2L), bandIds(recommendWithFilter(null, null, List.of(Genre.JAZZ), null)));
    }
}
