package com.umc.bscene.domain.notification.dto.response;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import java.util.List;

public record BandInviteNotificationDetailResponse(
        Long bandMemberId,
        Long bandId,
        String bandName,
        String bandProfileImageUrl,
        List<Genre> genres,
        List<Region> regions,
        Long acceptedMemberCount,
        BandMemberType memberType,
        BandMemberStatus status,
        boolean actionable
) {
}