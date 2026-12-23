package com.umc.bscene.domain.band.dto.response;

import java.util.List;

/**
 * @param fallback                취향·유사도 후보가 없어 인기·신생 밴드(콜드스타트 폴백)로 채웠는지 여부
 * @param recommendationRequestId 이 응답(페이지)의 추천 요청 ID. 앱이 추천 목록에서 밴드를 누를 때
 *                                프로필·상세 조회에 그대로 넘기면 추천 경유 클릭으로 기록된다.
 *                                노출 로그를 남기지 않는 구현(v1)에서는 null
 */
public record BandRecommendResponse(
        List<BandRecommendItem> bands,
        boolean hasNext,
        Long nextCursor,
        boolean fallback,
        String recommendationRequestId
) {
    public static BandRecommendResponse of(List<BandRecommendItem> bands, boolean hasNext, Long nextCursor) {
        return new BandRecommendResponse(bands, hasNext, nextCursor, false, null);
    }

    public static BandRecommendResponse of(
            List<BandRecommendItem> bands, boolean hasNext, Long nextCursor,
            boolean fallback, String recommendationRequestId) {
        return new BandRecommendResponse(bands, hasNext, nextCursor, fallback, recommendationRequestId);
    }
}
