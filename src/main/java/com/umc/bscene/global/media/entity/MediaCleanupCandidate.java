package com.umc.bscene.global.media.entity;

import com.umc.bscene.global.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;

// 삭제 후보 파일. dueAt이 지나면 정리 작업이 어디에서도 쓰지 않는지 확인한 뒤 스토리지에서 지운다 (V62)
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "media_cleanup_candidate",
        indexes = @Index(name = "idx_media_cleanup_candidate_due", columnList = "due_at"))
public class MediaCleanupCandidate extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "object_key", nullable = false, length = 512)
    private String objectKey;

    @Column(name = "due_at", nullable = false)
    private LocalDateTime dueAt;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    public MediaCleanupCandidate(String objectKey, LocalDateTime dueAt) {
        this.objectKey = objectKey;
        this.dueAt = dueAt;
    }

    public void retryAfter(Duration delay, LocalDateTime now) {
        this.attempts++;
        this.dueAt = now.plus(delay.multipliedBy(attempts));
    }
}
