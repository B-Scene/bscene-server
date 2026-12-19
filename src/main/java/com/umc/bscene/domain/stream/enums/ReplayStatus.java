package com.umc.bscene.domain.stream.enums;

/*
 * 라이브 다시보기 생성 상태. 목록·재생은 READY인 라이브만 노출한다.
 * NONE → UPLOADING(저장 요청) → READY(모든 세그먼트 업로드 완료) → EXPIRED(보관 기간 만료 삭제)
 */
public enum ReplayStatus {

    NONE,       // 다시보기 저장 요청 전
    UPLOADING,  // 저장 요청 후 세그먼트 업로드 중
    READY,      // 모든 세그먼트 업로드 완료. 목록·재생 노출
    EXPIRED     // 보관 기간(72시간)이 지나 삭제됨
}
