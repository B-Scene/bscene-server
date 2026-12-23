package com.umc.bscene.domain.band.dto;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;

/** 밴드별 장르 프로젝션 (청크 id IN 조회) */
public record BandGenreRow(
        Long bandId,
        Genre genre
) {
}
