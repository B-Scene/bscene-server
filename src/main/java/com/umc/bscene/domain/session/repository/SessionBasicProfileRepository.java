package com.umc.bscene.domain.session.repository;

import com.umc.bscene.domain.session.entity.SessionBasicProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.Collection;
import java.util.List;

public interface SessionBasicProfileRepository
        extends JpaRepository<SessionBasicProfile, Long> {

    Optional<SessionBasicProfile> findByUser_Id(Long userId);

    List<SessionBasicProfile> findAllByUser_IdIn(Collection<Long> userIds);

    // 회원 탈퇴 정리: 영속성 컨텍스트를 비우지 않는 벌크 연산 (탈퇴 트랜잭션의 다른 변경을 보존)
    @Modifying
    @Query("DELETE FROM SessionBasicProfile p WHERE p.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
