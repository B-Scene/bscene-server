package com.umc.bscene.domain.search.port;

import com.umc.bscene.domain.post.entity.Post;
import com.umc.bscene.domain.search.dto.index.PostIndexSource;

import java.util.List;
import java.util.Optional;

/**
 * 검색 색인이 게시물(영상/사진/글) 데이터를 조회하기 위한 포트 (adapter는 post 도메인이 구현).
 * 엔티티 조회는 band·tagList를 fetch join한 상태로 반환해야 한다.
 */
public interface PostPort {

    // 전체 재색인용 청크 : id가 lastId보다 큰 게시물을 id 오름차순으로 최대 size개 (keyset 페이징, 태그·첫 이미지 포함)
    List<PostIndexSource> findChunkForIndexing(Long lastId, int size);

    // 단건 색인용 : 게시물 조회 (없으면 empty → 문서 삭제 처리)
    Optional<Post> findByIdWithBandAndTags(Long postId);

    // 연쇄 재색인용 : 특정 밴드의 게시물 전체 (band·tagList fetch join)
    List<Post> findAllByBandIdWithBandAndTags(Long bandId);
}
