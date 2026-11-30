package com.umc.bscene.domain.notification.repository;

import com.umc.bscene.domain.notification.entity.NotificationSetting;
import com.umc.bscene.global.notification.enums.NotificationSettingType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface NotificationSettingRepository extends JpaRepository<NotificationSetting, Long> {

    // 사용자의 모드별 알림 설정 조회
    List<NotificationSetting> findAllByUser_IdAndSettingTypeIn(
            Long userId,
            Collection<NotificationSettingType> settingTypes
    );

    // 사용자의 특정 알림 설정 조회
    Optional<NotificationSetting> findByUser_IdAndSettingType(
            Long userId,
            NotificationSettingType settingType
    );

    // 회원 탈퇴 정리: 영속성 컨텍스트를 비우지 않는 벌크 연산 (탈퇴 트랜잭션의 다른 변경을 보존)
    @Modifying
    @Query("DELETE FROM NotificationSetting s WHERE s.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
