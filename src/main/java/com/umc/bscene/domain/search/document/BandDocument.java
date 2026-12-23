package com.umc.bscene.domain.search.document;

import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.search.dto.index.BandIndexSource;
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
 * 밴드 검색용 문서. 문서 ID = Band PK (재색인 시 같은 ID로 덮어써 멱등)
 */
@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
// createIndex=false : 인덱스 생성은 SearchIndexService.recreateIndex()가 전담 —
// 기동 시 ES 접속을 시도하지 않아 ES가 없어도(CI·장애 상황) 앱이 정상 기동한다
@Document(indexName = "bands", createIndex = false)
@Setting(settingPath = "elasticsearch/korean-settings.json")
public class BandDocument {

    @Id
    private Long id;

    // 페이징 안정성용 tie-breaker (정렬 전용 — _id는 정렬 불가라 doc_values 필드로 복제)
    @Field(type = FieldType.Long, index = false)
    private Long docId;

    // 더미 밴드 필터용 id 사본 (_id는 range 필터 불가, docId는 정렬 전용(index=false)이라 색인되는 필드를 별도로 둔다)
    @Field(type = FieldType.Long)
    private Long bandId;

    // 검색 대상 (name^3) + 완전 일치 가점용 raw + 접두어(부분 입력) 검색용 prefix
    // prefix는 색인만 잘게 썰고(korean_prefix) 검색어는 썰지 않는다(searchAnalyzer=korean) — 비대칭 필수
    @MultiField(
            mainField = @Field(type = FieldType.Text, analyzer = "korean", searchAnalyzer = "korean_search"),
            otherFields = {
                    @InnerField(suffix = "raw", type = FieldType.Keyword),
                    @InnerField(suffix = "prefix", type = FieldType.Text,
                            analyzer = "korean_prefix", searchAnalyzer = "korean")
            }
    )
    private String name;

    // 검색 대상 (소개글, 가중치 최하위)
    @Field(type = FieldType.Text, analyzer = "korean", searchAnalyzer = "korean_search")
    private String description;

    // 필터용 (밴드는 장르·지역 복수 — keyword 배열로 색인)
    // ES 필드명은 genre/region을 유지: SearchService 필터가 세 인덱스 공통으로 genre/region term을 쓰고,
    // keyword 필드는 배열을 그대로 받으므로 기존 매핑·문서(단일 값)와도 호환된다
    @Field(name = "genre", type = FieldType.Keyword)
    private List<String> genres;

    @Field(name = "region", type = FieldType.Keyword)
    private List<String> regions;

    // 정렬(동점 시 최신 등록순)용
    @Field(type = FieldType.Date, format = DateFormat.date_hour_minute_second)
    private LocalDateTime createdAt;

    // 인기순 정렬용 팔로워 수 (정렬 전용이라 역색인 제외) — 색인 시점 스냅샷, 새벽 전체 재색인이 하루 1회 갱신
    @Field(type = FieldType.Long, index = false)
    private Long popularity;

    // 표시용 (검색 대상 아님)
    @Field(type = FieldType.Keyword, index = false)
    private String profileImageUrl;

    // 단건·연쇄 색인용 (엔티티) : 전체 재색인과 같은 매핑 규칙을 쓰도록 색인 원천으로 바꿔 위임
    public static BandDocument from(Band band, long followerCount) {
        return from(new BandIndexSource(
                band.getId(),
                band.getName(),
                band.getDescription(),
                band.getGenres(),
                band.getRegions(),
                band.getCreatedAt(),
                band.getProfileImageUrl()
        ), followerCount);
    }

    // 전체 재색인용 (DTO projection)
    public static BandDocument from(BandIndexSource source, long followerCount) {
        return BandDocument.builder()
                .id(source.id())
                .docId(source.id())
                .bandId(source.id())
                .popularity(followerCount)
                .name(source.name())
                .description(source.description())
                .genres(source.genres().stream().map(Enum::name).toList())
                .regions(source.regions().stream().map(Enum::name).toList())
                .createdAt(source.createdAt())
                .profileImageUrl(source.profileImageUrl())
                .build();
    }
}
