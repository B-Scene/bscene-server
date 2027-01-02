package com.umc.bscene.domain.band.controller;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.dto.BandRecommendFilter;
import com.umc.bscene.domain.band.dto.response.BandRecommendResponse;
import com.umc.bscene.domain.band.service.BandRecommendationService;
import com.umc.bscene.domain.band.service.BandService;
import com.umc.bscene.domain.recommendation.enums.RecommendationSurface;
import com.umc.bscene.domain.recommendation.service.InteractionService;
import com.umc.bscene.global.exception.GlobalExceptionHandler;
import com.umc.bscene.global.security.entity.AuthMember;
import com.umc.bscene.support.StreamFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 장르/지역 복수 선택 쿼리 파라미터가 필터로 바인딩되는지 검증
@ExtendWith(MockitoExtension.class)
class BandControllerRecommendFilterTest {

    @Mock
    private BandService bandService;
    @Mock
    private BandRecommendationService bandRecommendationService;
    @Mock
    private InteractionService interactionService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new BandController(bandService, bandRecommendationService, interactionService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthMember(StreamFixtures.bandUser(7L)), null, List.of()));
        lenient().when(bandRecommendationService.getRecommendedBands(any(), any(), any(), anyBoolean(), any(), any()))
                .thenReturn(BandRecommendResponse.of(List.of(), false, null));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void verifyFilter(BandRecommendFilter filter) {
        verify(bandRecommendationService).getRecommendedBands(
                7L, null, null, true, RecommendationSurface.RECOMMEND_LIST, filter);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "genre=INDIE,JAZZ&region=SEOUL,BUSAN",
            "genre=INDIE&genre=JAZZ&region=SEOUL&region=BUSAN"
    })
    void 콤마와_반복_파라미터_모두_복수_선택으로_바인딩된다(String query) throws Exception {
        mockMvc.perform(get("/bands/recommendations?" + query)).andExpect(status().isOk());

        verifyFilter(new BandRecommendFilter(
                Set.of(Genre.INDIE, Genre.JAZZ), Set.of(Region.SEOUL, Region.BUSAN)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "genre=&region="})
    void 필터를_생략하거나_비우면_필터_없음으로_처리된다(String query) throws Exception {
        mockMvc.perform(get("/bands/recommendations?" + query)).andExpect(status().isOk());

        verifyFilter(BandRecommendFilter.none());
    }

    @Test
    void 존재하지_않는_장르_코드는_400을_반환한다() throws Exception {
        mockMvc.perform(get("/bands/recommendations?genre=INDIE,NOPE")).andExpect(status().isBadRequest());
    }
}
