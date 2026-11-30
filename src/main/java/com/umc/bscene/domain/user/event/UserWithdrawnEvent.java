package com.umc.bscene.domain.user.event;

/**
 * 회원 탈퇴 이벤트. UserWithdrawalService가 탈퇴 트랜잭션 안에서 발행한다.
 *
 * 각 도메인은 이 이벤트를 동기 리스너(@EventListener)로 받아 자기 테이블에 남은 탈퇴자 데이터를 정리한다.
 * 리스너는 같은 트랜잭션에서 실행되므로 하나라도 예외를 던지면 탈퇴 전체가 롤백된다.
 * (탈퇴를 막아야 하는 조건이 있으면 리스너에서 예외를 던지면 된다)
 *
 * 리스너 규칙
 * - 탈퇴 트랜잭션의 다른 변경을 지우지 않도록 clearAutomatically 벌크 연산을 쓰지 않는다.
 * - 리스너 사이의 실행 순서에 기대지 않는다. 탈퇴를 막는 검사만 @Order로 가장 먼저 실행한다.
 * - 외부 시스템 호출(푸시, 검색 색인, Apple 연결 해제 등)은 커밋 이후나 스케줄러에서 처리한다.
 *
 * @param userId 탈퇴하는 사용자 ID
 */
public record UserWithdrawnEvent(Long userId) {
}
