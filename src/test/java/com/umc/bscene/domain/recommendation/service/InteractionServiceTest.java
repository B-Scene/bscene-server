package com.umc.bscene.domain.recommendation.service;

import com.umc.bscene.domain.recommendation.repository.BandInteractionRepository;
import com.umc.bscene.domain.recommendation.repository.BandRecommendationLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class InteractionServiceTest {

    private static final Long USER_ID = 1L;
    private static final Long BAND_ID = 10L;

    @Mock
    private BandInteractionRepository bandInteractionRepository;
    @Mock
    private BandRecommendationLogRepository bandRecommendationLogRepository;

    @InjectMocks
    private InteractionService interactionService;

    @Test
    void 추천_요청_ID가_있으면_누적_클릭과_함께_노출_로그에_클릭을_표시한다() {
        interactionService.recordClick(USER_ID, BAND_ID, " req-1 ");

        verify(bandInteractionRepository).upsertInteraction(eq(USER_ID), eq(BAND_ID), any(), any(), any());
        verify(bandRecommendationLogRepository).markClicked(eq("req-1"), eq(USER_ID), eq(BAND_ID), any());
    }

    @Test
    void 추천_요청_ID가_없으면_누적_클릭만_기록한다() {
        interactionService.recordClick(USER_ID, BAND_ID, null);
        interactionService.recordClick(USER_ID, BAND_ID, "  ");
        interactionService.recordClick(USER_ID, BAND_ID);

        verify(bandRecommendationLogRepository, never()).markClicked(anyString(), anyLong(), anyLong(), any());
    }
}
