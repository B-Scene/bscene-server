package com.umc.bscene.domain.band.dto;

// Discord 검수(실존 확인) 채널로 보낼 밴드 생성 요청 정보
public record BandVerifyMessage(
        Long requestId,
        String bandName,
        String genres,      // 한글명 쉼표 구분, 예: "메탈, 하드록"
        String regions,
        String description,
        String profileImageUrl
) {
}
