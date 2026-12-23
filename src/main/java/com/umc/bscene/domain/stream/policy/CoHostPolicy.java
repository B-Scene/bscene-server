package com.umc.bscene.domain.stream.policy;

/**
 * 공동 진행자 규칙. 라이브 생성·예약 수정 요청 검증과 방송 중 인원 검증이 같은 상한을 쓴다.
 * 규칙이 바뀌면 이 클래스만 고친다.
 */
public final class CoHostPolicy {

    // 라이브 한 건의 공동 진행자 최대 인원 (송출자 제외). 검증 어노테이션에서도 쓰므로 컴파일 타임 상수로 둔다
    public static final int MAX_CO_HOSTS = 10;

    private CoHostPolicy() {
    }
}
