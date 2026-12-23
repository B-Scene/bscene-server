package com.umc.bscene.domain.band.dto.response;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import java.util.List;

public record BandProfileResponse(
        Long bandId,
        String name,
        List<Genre> genres,
        List<Region> regions,
        String profileImageUrl,
        String description,
        Long followerCount,
        Long memberCount,
        Long performanceCount
) {

    public static BandProfileResponse of(
            Band band,
            Long followerCount,
            Long memberCount,
            Long performanceCount
    ) {
        return new BandProfileResponse(
                band.getId(),
                band.getName(),
                band.getGenres(),
                band.getRegions(),
                band.getProfileImageUrl(),
                band.getDescription(),
                followerCount,
                memberCount,
                performanceCount
        );
    }

}
