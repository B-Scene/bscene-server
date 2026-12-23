package com.umc.bscene.domain.band.dto.response;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import java.util.List;

public record BandResponse(
        Long id,
        Long ownerId,
        String name,
        List<Genre> genres,
        List<Region> regions,
        String profileImageUrl,
        String description
) {
    public static BandResponse from(Band band) {
        return new BandResponse(
                band.getId(),
                band.getOwner().getId(),
                band.getName(),
                band.getGenres(),
                band.getRegions(),
                band.getProfileImageUrl(),
                band.getDescription()
        );
    }
}
