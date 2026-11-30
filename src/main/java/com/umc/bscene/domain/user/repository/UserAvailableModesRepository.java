package com.umc.bscene.domain.user.repository;

import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.entity.UserAvailableModes;
import com.umc.bscene.domain.user.enums.UserMode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface UserAvailableModesRepository extends JpaRepository<UserAvailableModes, Long> {

    List<UserAvailableModes> findAllByUser(User user);

    boolean existsByUserAndMode(User user, UserMode mode);

    // 회원 탈퇴 정리: 영속성 컨텍스트를 비우지 않는 벌크 연산 (탈퇴 트랜잭션의 다른 변경을 보존)
    @Modifying
    @Query("DELETE FROM UserAvailableModes m WHERE m.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
