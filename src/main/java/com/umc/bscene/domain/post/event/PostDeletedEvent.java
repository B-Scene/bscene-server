package com.umc.bscene.domain.post.event;

// 게시물 하드 삭제. 삭제 트랜잭션 안에서 동기로 처리된다
public record PostDeletedEvent(Long postId) {
}
