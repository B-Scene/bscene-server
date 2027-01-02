package com.umc.bscene.domain.band.service;

import com.umc.bscene.domain.band.dto.BandRecommendFilter;
import com.umc.bscene.domain.band.dto.response.BandRecommendResponse;
import com.umc.bscene.domain.recommendation.enums.RecommendationSurface;

public interface BandRecommendationService {

    // surface : 추천이 노출되는 화면. 노출 로그에 남겨 추천 목록과 팬홈 노출을 구분한다
    // filter : 유저가 고른 장르/지역 조건. 조건에 맞는 밴드 전체를 후보로 삼고 취향 점수로 정렬한다
    BandRecommendResponse getRecommendedBands(
            Long userId, Long cursor, Integer size, boolean withDummy, RecommendationSurface surface,
            BandRecommendFilter filter);

    // filter 생략 호출은 필터 없는 기존 추천 동작을 유지한다
    default BandRecommendResponse getRecommendedBands(
            Long userId, Long cursor, Integer size, boolean withDummy, RecommendationSurface surface) {
        return getRecommendedBands(userId, cursor, size, withDummy, surface, BandRecommendFilter.none());
    }

    // surface 생략 호출은 추천 목록 화면 노출로 기록한다
    default BandRecommendResponse getRecommendedBands(Long userId, Long cursor, Integer size, boolean withDummy) {
        return getRecommendedBands(userId, cursor, size, withDummy, RecommendationSurface.RECOMMEND_LIST);
    }

    // withDummy 생략 호출은 더미 밴드를 포함한 기존 동작을 유지한다
    default BandRecommendResponse getRecommendedBands(Long userId, Long cursor, Integer size) {
        return getRecommendedBands(userId, cursor, size, true);
    }
}
