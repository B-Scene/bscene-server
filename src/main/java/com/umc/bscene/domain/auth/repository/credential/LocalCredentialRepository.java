package com.umc.bscene.domain.auth.repository.credential;

import com.umc.bscene.domain.auth.entity.credential.LocalCredential;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface LocalCredentialRepository extends JpaRepository<LocalCredential, Long> {

    long countByUser_Id(Long userId);

    Optional<LocalCredential> findByLoginId(String loginId);
    Optional<LocalCredential> findByUser_Id(Long userId);

    // 회원 탈퇴 정리: 영속성 컨텍스트를 비우지 않는 벌크 연산 (탈퇴 트랜잭션의 다른 변경을 보존)
    @Modifying
    @Query("DELETE FROM LocalCredential c WHERE c.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
