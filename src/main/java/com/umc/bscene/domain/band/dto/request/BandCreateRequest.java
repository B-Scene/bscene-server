package com.umc.bscene.domain.band.dto.request;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record BandCreateRequest(

        @NotBlank
        @Size(max = 100)
        String name,

        @NotEmpty(message = "장르는 1개 이상 선택해야 합니다.")
        @Size(max = 3, message = "장르는 최대 3개까지 선택할 수 있습니다.")
        List<@NotNull Genre> genres,

        @NotEmpty(message = "활동 지역은 1개 이상 선택해야 합니다.")
        @Size(max = 2, message = "활동 지역은 최대 2개까지 선택할 수 있습니다.")
        List<@NotNull Region> regions,

        // 오너로 활동할 멤버 프로필: 기존 프로필 id 또는 새 프로필(활동명·파트) 중 정확히 하나만 보낸다
        Long bandMemberProfileId,

        @Valid
        BandMemberProfileCreateRequest ownerProfile,

        String profileImageUrl,

        @Size(max = 1000)
        String description
) {
}
