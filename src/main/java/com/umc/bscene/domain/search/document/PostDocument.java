package com.umc.bscene.domain.search.document;

import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.post.entity.Post;
import com.umc.bscene.domain.post.entity.PostTag;
import com.umc.bscene.domain.post.enums.PostType;
import com.umc.bscene.domain.search.dto.index.PostIndexSource;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.DateFormat;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;
import org.springframework.data.elasticsearch.annotations.InnerField;
import org.springframework.data.elasticsearch.annotations.MultiField;
import org.springframework.data.elasticsearch.annotations.Setting;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 게시물(Post — 영상/사진/글) 검색용 문서.
 * MySQL이 원본(source of truth)이고 이 문서는 검색용 사본 — 밴드명·장르·지역을 비정규화해서 담는다.
 * 문서 ID = Post PK (재색인 시 같은 ID로 덮어써 멱등)
 */
@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
// createIndex=false : 인덱스 생성은 SearchIndexService.recreateIndex()가 전담 (기동 시 ES 무접촉)
@Document(indexName = "posts", createIndex = false)
@Setting(settingPath = "elasticsearch/korean-settings.json")
public class PostDocument {

    @Id
    private Long id;

    // 페이징 안정성용 tie-breaker (정렬 전용 — _id는 정렬 불가라 doc_values 필드로 복제)
    @Field(type = FieldType.Long, index = false)
    private Long docId;

    // 게시물 종류 (VIDEO/PHOTO/TEXT) : 카드 표시용 + 향후 종류별 하위 필터 대비 keyword 색인
    @Field(type = FieldType.Keyword)
    private String postType;

    // 검색 대상 (가중치 : title^3) + 완전 일치 가점용 raw + 접두어(부분 입력) 검색용 prefix
    @MultiField(
            mainField = @Field(type = FieldType.Text, analyzer = "korean", searchAnalyzer = "korean_search"),
            otherFields = {
                    @InnerField(suffix = "raw", type = FieldType.Keyword),
                    @InnerField(suffix = "prefix", type = FieldType.Text,
                            analyzer = "korean_prefix", searchAnalyzer = "korean")
            }
    )
    private String title;

    // 검색 대상 (bandName^2) : 제목에 밴드명이 없어도 밴드명으로 검색되도록 비정규화
    @MultiField(
            mainField = @Field(type = FieldType.Text, analyzer = "korean", searchAnalyzer = "korean_search"),
            otherFields = {
                    @InnerField(suffix = "raw", type = FieldType.Keyword),
                    @InnerField(suffix = "prefix", type = FieldType.Text,
                            analyzer = "korean_prefix", searchAnalyzer = "korean")
            }
    )
    private String bandName;

    // 검색 대상 (tags^2) : 곡명 검색의 주 매칭 지점 — 동의어(곡명 별칭)의 최대 수혜 필드
    @Field(type = FieldType.Text, analyzer = "korean", searchAnalyzer = "korean_search")
    private List<String> tags;

    // 검색 대상 (가중치 1, 최하위)
    @Field(type = FieldType.Text, analyzer = "korean", searchAnalyzer = "korean_search")
    private String description;

    // 필터용 : 밴드의 장르·지역을 따름 (비정규화, 밴드가 복수 선택이라 keyword 배열)
    // ES 필드명은 genre/region 유지 (SearchService 공통 필터·기존 매핑 호환)
    @Field(name = "genre", type = FieldType.Keyword)
    private List<String> genres;

    @Field(name = "region", type = FieldType.Keyword)
    private List<String> regions;

    // 정렬(동점 시 최신순)·표시용
    @Field(type = FieldType.Date, format = DateFormat.date_hour_minute_second)
    private LocalDateTime uploadedAt;

    // 인기순 정렬용 — 게시물의 인기 지표는 "올린 밴드의 팔로워 수" (기획 확정). 색인 시점 스냅샷, 새벽 재색인이 갱신
    @Field(type = FieldType.Long, index = false)
    private Long popularity;

    // 표시용 미리보기 이미지 (검색 대상 아님) : VIDEO=썸네일, PHOTO=첫 사진, TEXT=없음
    @Field(type = FieldType.Keyword, index = false)
    private String thumbnailUrl;

    // 표시용 밴드 프로필 이미지 (검색 대상 아님) : 밴드 변경 시 연쇄 재색인으로 최신화되는 비정규화 필드
    @Field(type = FieldType.Keyword, index = false)
    private String bandProfileImageUrl;

    // 밴드 정보 변경 시 연쇄 재색인 대상 조회용
    @Field(type = FieldType.Long)
    private Long bandId;

    // 단건·연쇄 색인용 (엔티티) : 전체 재색인과 같은 매핑 규칙을 쓰도록 색인 원천으로 바꿔 위임
    // band는 반드시 fetch join으로 함께 조회된 상태여야 한다 (LAZY 프록시 추가 쿼리 방지)
    public static PostDocument from(Post post, long bandFollowerCount) {
        Band band = post.getBand();
        return from(new PostIndexSource(
                post.getId(),
                post.getType(),
                post.getTitle(),
                post.getDescription(),
                post.getThumbnailUrl(),
                post.getCreatedAt(),
                band.getId(),
                band.getName(),
                band.getGenres(),
                band.getRegions(),
                band.getProfileImageUrl(),
                post.getTagList().stream().map(PostTag::getTagName).toList(),
                firstPhotoUrl(post)
        ), bandFollowerCount);
    }

    // 전체 재색인용 (DTO projection + 청크 IN 조회로 채운 태그·첫 이미지)
    public static PostDocument from(PostIndexSource source, long bandFollowerCount) {
        return PostDocument.builder()
                .id(source.id())
                .docId(source.id())
                .popularity(bandFollowerCount)
                .postType(source.type().name())
                .title(source.title())
                .bandName(source.bandName())
                .tags(source.tags())
                .description(source.description())
                .genres(source.bandGenres().stream().map(Enum::name).toList())
                .regions(source.bandRegions().stream().map(Enum::name).toList())
                .uploadedAt(source.createdAt())
                .thumbnailUrl(resolveThumbnailUrl(source))
                .bandProfileImageUrl(source.bandProfileImageUrl())
                .bandId(source.bandId())
                .build();
    }

    // 미리보기 이미지 규칙은 팬홈 카드와 동일
    private static String resolveThumbnailUrl(PostIndexSource source) {
        return switch (source.type()) {
            case VIDEO -> source.thumbnailUrl();
            case PHOTO -> source.firstMediaUrl();
            case TEXT -> null;
        };
    }

    // PHOTO의 mediaList는 fetch join 불가(tagList와 List 2개 동시 fetch join 제약)라 LAZY 로딩 쿼리 1개를 유발
    // — 단건·연쇄 색인은 비동기 경로에서만 실행되므로 수용 (PHOTO가 아니면 mediaList를 건드리지 않는다)
    private static String firstPhotoUrl(Post post) {
        if (post.getType() != PostType.PHOTO || post.getMediaList().isEmpty()) return null;
        return post.getMediaList().getFirst().getMediaUrl();
    }
}
