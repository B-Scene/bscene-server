package com.umc.bscene.domain.band.repository;

import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import com.umc.bscene.domain.band.annotation.IncludesPendingBands;
import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.dto.BandGenreRow;
import com.umc.bscene.domain.band.dto.BandIndexRow;
import com.umc.bscene.domain.band.dto.BandRegionRow;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BandRepository extends JpaRepository<Band, Long> {

    // 밴드명 중복 검사 (상태별) - 생성/개명 규칙은 (name, status) 복합 유니크와 동일 기준을 쓴다
    boolean existsByNameAndStatus(String name, BandStatus status);

    // 검수 수락 시 동명의 기존 ACCEPTED 밴드(더미) 교체 대상 조회
    Optional<Band> findByNameAndStatus(String name, BandStatus status);

    // 검수 통과 밴드 전체 조회 (검색 전체 색인용)
    List<Band> findAllByStatus(BandStatus status);

    // SearchAdapter에서 사용 : 검색 전체 재색인 청크 조회 (id keyset 페이징 — 색인에 필요한 스칼라만 DTO projection)
    @Query("""
select new com.umc.bscene.domain.band.dto.BandIndexRow(
    b.id, b.name, b.description, b.createdAt, b.profileImageUrl
)
from Band b
where b.status = :status
    and b.id > :lastId
order by b.id asc
""")
    List<BandIndexRow> findIndexChunkByStatus(
            @Param("status") BandStatus status,
            @Param("lastId") Long lastId,
            Pageable pageable
    );

    // SearchAdapter에서 사용 : 재색인 청크 밴드들의 장르 일괄 조회
    @IncludesPendingBands(reason = "검수 통과 밴드만 읽은 청크의 id로 조회한다")
    @Query("""
select new com.umc.bscene.domain.band.dto.BandGenreRow(b.id, g)
from Band b join b.genres g
where b.id in :bandIds
""")
    List<BandGenreRow> findGenresByBandIds(@Param("bandIds") List<Long> bandIds);

    // SearchAdapter에서 사용 : 재색인 청크 밴드들의 지역 일괄 조회
    @IncludesPendingBands(reason = "검수 통과 밴드만 읽은 청크의 id로 조회한다")
    @Query("""
select new com.umc.bscene.domain.band.dto.BandRegionRow(b.id, r)
from Band b join b.regions r
where b.id in :bandIds
""")
    List<BandRegionRow> findRegionsByBandIds(@Param("bandIds") List<Long> bandIds);

    // 검수 통과 밴드 단건 조회 (검색 단건 색인 게이트용 — PENDING이면 empty)
    Optional<Band> findByIdAndStatus(Long id, BandStatus status);

    // 검수 통과 밴드 존재 확인 (팔로우 대상 검증 등 공개 경로용)
    boolean existsByIdAndStatus(Long id, BandStatus status);

    // 검수 통과 밴드만 id 목록으로 조회 (추천 후보 하이드레이션용)
    List<Band> findAllByIdInAndStatus(Collection<Long> ids, BandStatus status);

    // 밴드 추천 후보군 조회 : 선호 장르가 일치하는 검수 통과 밴드
    @Query("""
select distinct b
from Band b
join b.genres g
where g in :genres
    and b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED
""")
    List<Band> findByGenreIn(@Param("genres") Collection<Genre> genres);

    // 밴드 추천 후보군 조회 : 선호 지역이 일치하는 검수 통과 밴드
    @Query("""
select distinct b
from Band b
join b.regions r
where r in :regions
    and b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED
""")
    List<Band> findByRegionIn(@Param("regions") Collection<Region> regions);

    // 밴드 추천 콜드스타트 폴백 보완 : 팔로우 데이터가 부족할 때 채울 최근 생성 밴드 (신생 밴드 노출 기회 제공)
    @Query("""
select b
from Band b
where b.status = com.umc.bscene.domain.band.enums.BandStatus.ACCEPTED
order by b.createdAt desc
""")
    List<Band> findAllByOrderByCreatedAtDesc(Pageable pageable);

    // 사용자의 현재 활성화된 밴드 멤버 프로필이 소속된 밴드 id 조회 (수락된 정식 멤버 기준, 먼저 가입한 밴드 순)
    @Query("""
select b.id
from Band b
    inner join b.bandMembers bm
where bm.user.id = :userId
    and bm.bandMemberProfile.active = true
    and bm.memberType = :memberType
    and bm.status = :status
order by bm.id asc
""")
    @IncludesPendingBands(reason = "소속 멤버 관점 조회(내 밴드 목록) - PENDING 밴드도 포함해야 한다")
    List<Long> findBandIdsByActiveProfile(
            @Param("userId") Long userId,
            @Param("memberType") BandMemberType memberType,
            @Param("status") BandMemberStatus status
    );

    // 회원 탈퇴 시 오너 권한 처리 대상 밴드
    @IncludesPendingBands(reason = "회원 탈퇴의 오너 권한 처리 - 검수 중(PENDING)인 자기 밴드도 정리해야 한다")
    List<Band> findAllByOwner_Id(Long ownerId);

    // 초대 링크 발급처럼 밴드 단위로 한 번에 하나만 처리해야 하는 작업을 줄 세운다 (SELECT ... FOR UPDATE)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Band b WHERE b.id = :id")
    @IncludesPendingBands(reason = "관리 권한 확인 전 잠금용 조회 - 결과를 외부에 노출하지 않는다")
    Optional<Band> findByIdForUpdate(@Param("id") Long id);
}
