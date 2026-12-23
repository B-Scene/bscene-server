package com.umc.bscene.domain.post.dto;

/** 게시물별 미디어 URL 프로젝션 (청크 id IN 조회 — 엔티티를 영속성 컨텍스트에 올리지 않는다) */
public record PostMediaUrl(
        Long postId,
        String mediaUrl
) {
}
