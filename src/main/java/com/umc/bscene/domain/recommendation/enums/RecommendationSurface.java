package com.umc.bscene.domain.recommendation.enums;

/**
 * 추천이 노출된 화면. 같은 추천 로직을 여러 화면이 재사용하므로 노출 로그에서 출처를 구분한다.
 */
public enum RecommendationSurface {
    RECOMMEND_LIST,
    FAN_HOME
}
