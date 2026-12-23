package com.umc.bscene.domain.band.dto.request;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

// 모든 필드 선택 — null(장르·지역은 빈 목록 포함)이면 기존 값 유지
public record BandUpdateRequest(
        String name,

        @Size(max = 3, message = "장르는 최대 3개까지 선택할 수 있습니다.")
        List<@NotNull Genre> genres,

        @Size(max = 2, message = "활동 지역은 최대 2개까지 선택할 수 있습니다.")
        List<@NotNull Region> regions,

        String profileImageUrl,
        Boolean deleteProfileImage,
        String description
) {
}
