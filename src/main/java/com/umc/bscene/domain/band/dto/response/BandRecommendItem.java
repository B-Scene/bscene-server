package com.umc.bscene.domain.band.dto.response;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import java.util.List;

public record BandRecommendItem(
        Long bandId,
        String name,
        List<Genre> genres,
        List<Region> regions,
        String profileImageUrl,
        String description,
        double score,
        String reason
) {
    public static BandRecommendItem of(Band band, double score, String reason) {
        return new BandRecommendItem(
                band.getId(),
                band.getName(),
                band.getGenres(),
                band.getRegions(),
                band.getProfileImageUrl(),
                band.getDescription(),
                score,
                reason
        );
    }
}
