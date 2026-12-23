package com.umc.bscene.domain.user.dto.response;

import java.util.List;

public record MyBandProfile(
        Long bandId,
        Long bandMemberProfileId,
        String profileImageUrl,
        String bandName,
        List<String> genres,    // 장르 한글명 목록
        List<String> regions,   // 지역 한글명 목록
        Boolean isActive
){
}
