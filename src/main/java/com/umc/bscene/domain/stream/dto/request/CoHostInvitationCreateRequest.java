package com.umc.bscene.domain.stream.dto.request;

import jakarta.validation.constraints.NotNull;

public record CoHostInvitationCreateRequest(
        // 방송 중 공동 진행자로 초대할 밴드 멤버의 유저 ID (예약 편집 화면 coHostCandidates의 userId와 같은 값)
        @NotNull(message = "초대할 멤버의 userId는 비어있을 수 없습니다.")
        Long userId
) {
}
