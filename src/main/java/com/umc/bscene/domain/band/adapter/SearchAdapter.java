package com.umc.bscene.domain.band.adapter;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.dto.BandGenreRow;
import com.umc.bscene.domain.band.dto.BandIndexRow;
import com.umc.bscene.domain.band.dto.BandRegionRow;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.search.dto.index.BandIndexSource;
import com.umc.bscene.domain.search.port.BandPort;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 검색 색인의 BandPort를 band 도메인이 구현하는 어댑터.
 * 검수 통과(ACCEPTED) 밴드만 색인 대상 — PENDING 밴드에 대해 empty를 반환하면
 * SearchIndexService가 해당 밴드의 기존 검색 문서를 삭제한다.
 */
@RequiredArgsConstructor
public class SearchAdapter implements BandPort {

    private final BandRepository bandRepository;

    @Override
    public List<BandIndexSource> findChunkForIndexing(Long lastId, int size) {
        List<BandIndexRow> rows = bandRepository.findIndexChunkByStatus(BandStatus.ACCEPTED, lastId, PageRequest.ofSize(size));
        if (rows.isEmpty()) return List.of();

        // 장르·지역은 컬렉션이라 청크 id로 따로 읽어 채운다 (순서는 Band.getGenres()·getRegions()와 같은 enum 선언 순)
        List<Long> bandIds = rows.stream().map(BandIndexRow::id).toList();
        Map<Long, List<Genre>> genresByBandId = bandRepository.findGenresByBandIds(bandIds).stream()
                .sorted(Comparator.comparing(BandGenreRow::genre))
                .collect(Collectors.groupingBy(BandGenreRow::bandId, Collectors.mapping(BandGenreRow::genre, Collectors.toList())));
        Map<Long, List<Region>> regionsByBandId = bandRepository.findRegionsByBandIds(bandIds).stream()
                .sorted(Comparator.comparing(BandRegionRow::region))
                .collect(Collectors.groupingBy(BandRegionRow::bandId, Collectors.mapping(BandRegionRow::region, Collectors.toList())));

        return rows.stream()
                .map(row -> new BandIndexSource(
                        row.id(),
                        row.name(),
                        row.description(),
                        genresByBandId.getOrDefault(row.id(), List.of()),
                        regionsByBandId.getOrDefault(row.id(), List.of()),
                        row.createdAt(),
                        row.profileImageUrl()
                ))
                .toList();
    }

    @Override
    public Optional<Band> findById(Long bandId) {
        return bandRepository.findByIdAndStatus(bandId, BandStatus.ACCEPTED);
    }
}
