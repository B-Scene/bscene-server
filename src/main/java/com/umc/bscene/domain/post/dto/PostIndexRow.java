package com.umc.bscene.domain.post.dto;

import com.umc.bscene.domain.post.enums.PostType;

import java.time.LocalDateTime;

/** 검색 재색인 청크 조회용 게시물 스칼라 프로젝션 (밴드 비정규화 필드 포함, 태그·미디어·밴드 장르·지역은 별도 IN 조회) */
public record PostIndexRow(
        Long id,
        PostType type,
        String title,
        String description,
        String thumbnailUrl,
        LocalDateTime createdAt,
        Long bandId,
        String bandName,
        String bandProfileImageUrl
) {
}
