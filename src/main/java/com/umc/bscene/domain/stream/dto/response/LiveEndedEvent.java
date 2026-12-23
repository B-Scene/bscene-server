package com.umc.bscene.domain.stream.dto.response;

/*
 * 라이브 종료 SSE 이벤트(liveEnded) payload.
 * 송출자의 종료 요청과 서버의 자동 종료(송출 끊김 확정, 방치 라이브 정리) 모두 같은 이벤트를 보낸다.
 * 방의 모든 구독자(진행자·청취자·보기 전용)에게 보낸 직후 서버가 연결을 닫는다
 */
public record LiveEndedEvent(
        Long liveId
) {
}
