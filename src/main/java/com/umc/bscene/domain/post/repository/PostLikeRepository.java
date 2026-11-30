package com.umc.bscene.domain.post.repository;

import com.umc.bscene.domain.post.entity.PostLike;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PostLikeRepository extends JpaRepository<PostLike, Long> {

    // 사용자가 콘텐츠에 좋아요를 눌렀는지 확인 (상세 페이지 하트 상태 + 중복 등록 방지)
    boolean existsByPost_IdAndUser_Id(Long postId, Long userId);

    // 콘텐츠의 좋아요 수 집계
    long countByPost_Id(Long postId);

    // 좋아요 해제 (없으면 아무 일도 하지 않음 — 멱등 처리)
    void deleteByPost_IdAndUser_Id(Long postId, Long userId);

    // 회원 탈퇴 정리: 영속성 컨텍스트를 비우지 않는 벌크 연산 (탈퇴 트랜잭션의 다른 변경을 보존)
    @Modifying
    @Query("DELETE FROM PostLike l WHERE l.user.id = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
