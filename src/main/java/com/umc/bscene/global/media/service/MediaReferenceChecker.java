package com.umc.bscene.global.media.service;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 파일 주소를 저장하는 모든 컬럼에서 해당 파일을 아직 쓰는지 확인한다.
 * 새 이미지·파일 컬럼을 추가하면 여기에도 등록해야 정리 작업이 그 파일을 지우지 않는다.
 * 삭제(soft delete)된 행도 참조로 본다.
 */
@Component
@RequiredArgsConstructor
public class MediaReferenceChecker {

    // MediaReferenceCoverageTest가 엔티티의 파일 주소 컬럼이 빠짐없이 들어 있는지 검사한다
    static final List<String> REFERENCES = List.of(
            "Band.profileImageUrl",
            "Performance.posterImageUrl",
            "Post.thumbnailUrl",
            "PostMedia.mediaUrl",
            "SessionApplicationLink.url",
            "SessionApplicationLink.thumbnailUrl",
            "SessionBasicProfile.profileImageUrl",
            "AudioStream.thumbnailImageUrl",
            "FanProfile.profileImageUrl"
    );

    private final EntityManager entityManager;

    // fileId: 객체 키의 UUID. 저장된 주소가 퍼센트 인코딩돼 있어도 ASCII인 UUID로는 항상 찾을 수 있다
    @Transactional(readOnly = true)
    public boolean isReferenced(String fileId) {
        String pattern = "%" + fileId + "%";
        for (String reference : REFERENCES) {
            String[] parts = reference.split("\\.");
            Long count = entityManager.createQuery(
                            "SELECT COUNT(e) FROM " + parts[0] + " e WHERE e." + parts[1] + " LIKE :pattern",
                            Long.class)
                    .setParameter("pattern", pattern)
                    .getSingleResult();
            if (count > 0) {
                return true;
            }
        }
        return false;
    }
}
