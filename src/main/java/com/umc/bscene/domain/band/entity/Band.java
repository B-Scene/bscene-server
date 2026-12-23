package com.umc.bscene.domain.band.entity;

import com.fasterxml.jackson.annotation.JsonBackReference;
import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.global.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Entity
@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "Band",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_band_name_status",
                columnNames = {"name", "status"}
        )
)
public class Band extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 밴드를 개설한 오너 (멤버 초대/제거 권한을 가짐)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ownerId", nullable = false)
    private User owner;

    @Column(nullable = false, length = 100)
    private String name;

    // 기본 PENDING(fail-closed): 상태 지정을 잊어도 미검수 밴드가 노출되지 않는 방향으로 실패
    @Builder.Default
    @Column(nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private BandStatus status = BandStatus.PENDING;

    // 밴드 장르 (복수 선택)
    // 밴드가 노출되는 거의 모든 응답에 쓰이고 open-in-view=false라 트랜잭션 밖 접근이 잦아 EAGER로 둔다.
    // Set이라 MultipleBagFetchException이 없고, @BatchSize로 목록 조회 시 N+1 대신 IN 배치 조회
    @Builder.Default
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "BandGenres",
            joinColumns = @JoinColumn(name = "bandId"),
            uniqueConstraints = @UniqueConstraint(
                    name = "uk_band_genres_band_genre",
                    columnNames = {"bandId", "genre"}
            )
    )
    @Column(name = "genre", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    @BatchSize(size = 100)
    private Set<Genre> genres = new HashSet<>();

    // 밴드 활동 지역 (복수 선택)
    @Builder.Default
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "BandRegions",
            joinColumns = @JoinColumn(name = "bandId"),
            uniqueConstraints = @UniqueConstraint(
                    name = "uk_band_regions_band_region",
                    columnNames = {"bandId", "region"}
            )
    )
    @Column(name = "region", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    @BatchSize(size = 100)
    private Set<Region> regions = new HashSet<>();

    @Column(length = 500)
    private String profileImageUrl;

    @Column(length = 1000)
    private String description;

    @JsonBackReference
    @OneToMany(mappedBy = "band")
    private List<BandMember> bandMembers;

    // 응답 순서가 요청마다 흔들리지 않도록 enum 선언 순서로 정렬해 반환
    public List<Genre> getGenres() {
        return genres.stream().sorted(Comparator.naturalOrder()).toList();
    }

    public List<Region> getRegions() {
        return regions.stream().sorted(Comparator.naturalOrder()).toList();
    }

    // 장르 한글명 목록, 예: ["메탈", "하드록"]
    public List<String> getGenreNames() {
        return getGenres().stream().map(Genre::getName).toList();
    }

    // 지역 한글명 목록, 예: ["서울", "경기"]
    public List<String> getRegionNames() {
        return getRegions().stream().map(Region::getName).toList();
    }

    public boolean hasAnyGenre(Collection<Genre> candidates) {
        return genres.stream().anyMatch(candidates::contains);
    }

    public boolean hasAnyRegion(Collection<Region> candidates) {
        return regions.stream().anyMatch(candidates::contains);
    }

    // null/빈 목록은 "변경 없음"으로 본다 (PATCH 시맨틱)
    public void update(
            String name,
            Collection<Genre> genres,
            Collection<Region> regions,
            String profileImageUrl,
            String description
    ) {
        if (name != null) this.name = name;
        if (genres != null && !genres.isEmpty()) {
            this.genres.clear();
            this.genres.addAll(genres);
        }
        if (regions != null && !regions.isEmpty()) {
            this.regions.clear();
            this.regions.addAll(regions);
        }
        if (profileImageUrl != null) this.profileImageUrl = profileImageUrl;
        if (description != null) this.description = description;
    }

    public void transferOwnership(User newOwner) {
        this.owner = newOwner;
    }

    public void deleteProfileImage() {
        this.profileImageUrl = null;
    }

    public void accept() {
        this.status = BandStatus.ACCEPTED;
    }

    public boolean isPending() {
        return this.status == BandStatus.PENDING;
    }
}
