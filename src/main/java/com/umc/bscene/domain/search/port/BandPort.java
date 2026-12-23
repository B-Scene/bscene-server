package com.umc.bscene.domain.search.port;

import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.search.dto.index.BandIndexSource;

import java.util.List;
import java.util.Optional;

/**
 * 검색 색인이 밴드 데이터를 조회하기 위한 포트 (adapter는 band 도메인이 구현).
 */
public interface BandPort {

    // 전체 재색인용 청크 : id가 lastId보다 큰 밴드를 id 오름차순으로 최대 size개 (keyset 페이징, DTO projection)
    List<BandIndexSource> findChunkForIndexing(Long lastId, int size);

    // 단건 색인용 : 밴드 조회 (없으면 색인 대신 문서 삭제 처리)
    Optional<Band> findById(Long bandId);
}
