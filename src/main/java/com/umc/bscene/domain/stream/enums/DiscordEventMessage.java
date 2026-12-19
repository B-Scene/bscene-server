package com.umc.bscene.domain.stream.enums;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
@Getter
public enum DiscordEventMessage {

    USER_REPORT_EVENT(
            """
                    ## 🚨 라이브 채팅 내 신고
                    - 신고자 기본 키 : %d
                    - 신고 대상 기본 키 : %d
                    - 신고 유형 : %s
                    - 채팅 내역 : %s
                    - 상세 설명 : %s
                    """
    ),

    // 운영자용: 보관 기간이 지난 다시보기의 S3·DB 삭제가 연속으로 실패한 라이브
    REPLAY_EXPIRATION_DELETE_FAILED(
            """
                    ## ⚠️ 다시보기 만료 삭제 반복 실패
                    - 라이브 기본 키 : %d
                    - 연속 실패 횟수 : %d
                    - 마지막 오류 : %s
                    - 보관 기간(72시간)이 지난 다시보기 파일과 행이 남아 있습니다. 목록·재생에서는 숨겨지지만 저장소와 DB 확인이 필요합니다.
                    """
    );

    private final String content;
}
