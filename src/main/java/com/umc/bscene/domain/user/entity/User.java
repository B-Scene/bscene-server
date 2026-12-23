package com.umc.bscene.domain.user.entity;

import com.umc.bscene.domain.user.enums.Gender;
import com.umc.bscene.domain.user.enums.UserMode;
import com.umc.bscene.domain.user.enums.UserRole;
import com.umc.bscene.domain.user.enums.UserStatus;
import com.umc.bscene.global.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Getter
@Builder
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "User")
public class User extends BaseEntity {

    // 탈퇴 회원의 표시 이름. 대화·지원 이력처럼 상대방에게 남는 기록에서 실명 대신 노출된다
    public static final String WITHDRAWN_NAME = "탈퇴한 사용자";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 10)
    private String name;

    // 가입 시 필수지만 탈퇴하면 파기하므로 컬럼은 nullable (V61). 활성 회원은 항상 값이 있다
    @Column
    private LocalDate birthDate;

    @Column
    @Enumerated(EnumType.STRING)
    private Gender gender;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private UserRole role = UserRole.USER;

    @Column
    @Enumerated(EnumType.STRING)
    private UserMode currentMode;

    @Column(nullable = false)
    @Builder.Default
    private Boolean onboardingCompleted = false;

    @Column
    private LocalDateTime onboardingCompletedAt;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private UserStatus status = UserStatus.ACTIVE;

    @Column
    private LocalDateTime deletedAt;

    // 온보딩 완료 처리: 현재 모드 설정 + 완료 플래그/시각 기록
    public void completeOnboarding(UserMode currentMode) {
        this.currentMode = currentMode;
        this.onboardingCompleted = true;
        this.onboardingCompletedAt = LocalDateTime.now();
    }

    public void changeName(String name) {
        this.name = name;
    }

    public void changeMode(UserMode mode) {
        this.currentMode = mode;
    }
    public void toggleMode() {
        if (this.currentMode.equals(UserMode.BAND))
            this.currentMode = UserMode.FAN;
        else if (this.currentMode.equals(UserMode.FAN))
            this.currentMode = UserMode.BAND;
    }

    // 회원 탈퇴: 행은 남기고(댓글·대화·신고 이력 등의 FK 보존) 상태 전환 + 실명 익명화.
    // 생년월일·성별은 실명·연락처·소셜 식별자가 모두 지워진 뒤에는 개인을 특정할 수 없어 통계용으로 남긴다
    public void withdraw() {
        this.status = UserStatus.DELETED;
        this.deletedAt = LocalDateTime.now();
        this.name = WITHDRAWN_NAME;
        // 개인정보 처리방침상 생년월일·성별은 탈퇴 시까지 보관 → 탈퇴 즉시 파기
        this.birthDate = null;
        this.gender = null;
    }

    public boolean isWithdrawn() {
        return this.status == UserStatus.DELETED;
    }
}
