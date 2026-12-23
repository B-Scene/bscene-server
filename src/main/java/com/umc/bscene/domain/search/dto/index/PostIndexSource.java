package com.umc.bscene.domain.search.dto.index;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.post.enums.PostType;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 게시물 문서 색인 원천 (PostPort 청크 조회 결과).
 * 스칼라는 DTO projection, 컬렉션(태그·첫 이미지·밴드 장르·지역)은 청크 id IN 조회로 post 어댑터가 채운다
 * — 컬렉션 fetch join에 페이징을 걸면 Hibernate가 메모리에서 페이징(HHH90003004)하기 때문.
 *
 * @param thumbnailUrl  VIDEO 게시물의 썸네일 (다른 종류는 사용하지 않음)
 * @param firstMediaUrl PHOTO 게시물의 첫 이미지 (다른 종류는 null)
 */
public record PostIndexSource(
        Long id,
        PostType type,
        String title,
        String description,
        String thumbnailUrl,
        LocalDateTime createdAt,
        Long bandId,
        String bandName,
        List<Genre> bandGenres,
        List<Region> bandRegions,
        String bandProfileImageUrl,
        List<String> tags,
        String firstMediaUrl
) {
}
