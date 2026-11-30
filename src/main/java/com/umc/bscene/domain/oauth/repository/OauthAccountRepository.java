package com.umc.bscene.domain.oauth.repository;

import com.umc.bscene.domain.oauth.entity.OauthAccount;
import com.umc.bscene.domain.oauth.enums.SocialProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;

import java.util.Optional;
import java.util.List;

public interface OauthAccountRepository extends JpaRepository<OauthAccount, Long> {

    Optional<OauthAccount> findFirstByUser_IdOrderByIdAsc(Long userId);

    long countByUser_Id(Long userId);

    // User를 함께 조회(fetch join)하여 지연 로딩 예외(LazyInitializationException) 방지
    @Query("SELECT oa FROM OauthAccount oa JOIN FETCH oa.user " +
            "WHERE oa.provider = :provider AND oa.providerUid = :providerUid")
    Optional<OauthAccount> findByProviderAndProviderUid(
            @Param("provider") SocialProvider provider,
            @Param("providerUid") String providerUid
    );

    List<OauthAccount> findAllByUser_Id(Long userId);

    // 회원 탈퇴 정리: 영속성 컨텍스트를 비우지 않는 벌크 연산 (탈퇴 트랜잭션의 다른 변경을 보존)
    @Modifying
    @Query("DELETE FROM OauthAccount a WHERE a.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
