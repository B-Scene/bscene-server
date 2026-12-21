package com.umc.bscene.global.media.repository;

import com.umc.bscene.global.media.entity.MediaCleanupCandidate;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface MediaCleanupCandidateRepository extends JpaRepository<MediaCleanupCandidate, Long> {

    List<MediaCleanupCandidate> findByDueAtLessThanEqualOrderByDueAtAsc(LocalDateTime now, Pageable pageable);
}
