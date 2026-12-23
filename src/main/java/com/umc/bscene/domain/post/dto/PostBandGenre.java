package com.umc.bscene.domain.post.dto;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;

/** 게시물별 밴드 장르 프로젝션 (청크 id IN 조회) */
public record PostBandGenre(
        Long postId,
        Genre genre
) {
}
