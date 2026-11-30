package com.umc.bscene.domain.session.repository;

import com.umc.bscene.domain.session.entity.SessionRecruitmentSearchKeyword;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SessionRecruitmentSearchKeywordRepository
        extends JpaRepository<SessionRecruitmentSearchKeyword, Long> {

    List<SessionRecruitmentSearchKeyword> findAllByUserIdOrderBySearchedAtDesc(Long userId);

    Optional<SessionRecruitmentSearchKeyword> findByUserIdAndKeyword(Long userId, String keyword);

    void deleteBySessionRecruitmentSearchKeywordIdAndUserId(Long keywordId, Long userId);

    // 회원 탈퇴 정리: 영속성 컨텍스트를 비우지 않는 벌크 연산 (탈퇴 트랜잭션의 다른 변경을 보존)
    @Modifying
    @Query("DELETE FROM SessionRecruitmentSearchKeyword k WHERE k.userId = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
