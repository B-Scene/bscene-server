package com.umc.bscene.domain.post.adapter;

import com.umc.bscene.domain.post.dto.PostIndexRow;
import com.umc.bscene.domain.post.dto.PostMediaUrl;
import com.umc.bscene.domain.post.dto.PostTagName;
import com.umc.bscene.domain.post.entity.Post;
import com.umc.bscene.domain.post.enums.PostType;
import com.umc.bscene.domain.post.repository.PostRepository;
import com.umc.bscene.domain.search.dto.index.PostIndexSource;
import com.umc.bscene.domain.search.port.PostPort;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 검색 색인의 PostPort를 post 도메인이 구현하는 어댑터.
 * 색인 대상은 게시물 전체 (탐색 화면의 "게시물" 섹션 — 영상/사진/글).
 */
@RequiredArgsConstructor
public class SearchAdapter implements PostPort {

    private final PostRepository postRepository;

    // 스칼라 청크(keyset) 1번 + 그 청크 id로 태그·첫 이미지 IN 조회 → 메모리 조립
    // 전부 DTO projection이라 엔티티가 영속성 컨텍스트에 쌓이지 않는다 (OSIV가 켜진 요청 경로에서도 동일)
    @Override
    public List<PostIndexSource> findChunkForIndexing(Long lastId, int size) {
        List<PostIndexRow> rows = postRepository.findIndexChunk(lastId, PageRequest.ofSize(size));
        if (rows.isEmpty()) return List.of();    // IN () 는 JPQL 문법 오류라 방어

        List<Long> postIds = rows.stream().map(PostIndexRow::id).toList();
        Map<Long, List<String>> tagsByPostId = postRepository.findTagNamesByPostIds(postIds).stream()
                .collect(Collectors.groupingBy(
                        PostTagName::postId,
                        Collectors.mapping(PostTagName::tagName, Collectors.toList())
                ));

        // 미리보기 이미지로 첫 이미지를 쓰는 건 PHOTO뿐이라 PHOTO 게시물의 미디어만 조회
        // (쿼리가 sortOrder asc 정렬 → 게시물별로 처음 만난 행이 첫 이미지)
        List<Long> photoPostIds = rows.stream()
                .filter(row -> row.type() == PostType.PHOTO)
                .map(PostIndexRow::id)
                .toList();
        Map<Long, String> firstMediaUrlByPostId = photoPostIds.isEmpty()
                ? Map.of()
                : postRepository.findMediaUrlsByPostIds(photoPostIds).stream()
                        .collect(Collectors.toMap(PostMediaUrl::postId, PostMediaUrl::mediaUrl, (first, next) -> first));

        return rows.stream()
                .map(row -> toIndexSource(row, tagsByPostId, firstMediaUrlByPostId))
                .toList();
    }

    @Override
    public Optional<Post> findByIdWithBandAndTags(Long postId) {
        return postRepository.findByIdWithBandAndTags(postId);
    }

    @Override
    public List<Post> findAllByBandIdWithBandAndTags(Long bandId) {
        return postRepository.findAllByBandIdWithBandAndTags(bandId);
    }

    private PostIndexSource toIndexSource(
            PostIndexRow row,
            Map<Long, List<String>> tagsByPostId,
            Map<Long, String> firstMediaUrlByPostId
    ) {
        return new PostIndexSource(
                row.id(),
                row.type(),
                row.title(),
                row.description(),
                row.thumbnailUrl(),
                row.createdAt(),
                row.bandId(),
                row.bandName(),
                row.bandGenre(),
                row.bandRegion(),
                row.bandProfileImageUrl(),
                tagsByPostId.getOrDefault(row.id(), List.of()),
                firstMediaUrlByPostId.get(row.id())
        );
    }
}
