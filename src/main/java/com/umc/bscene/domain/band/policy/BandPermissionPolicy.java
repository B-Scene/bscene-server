package com.umc.bscene.domain.band.policy;

import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import com.umc.bscene.domain.band.repository.BandMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 밴드 역할별 권한 판정 규칙.
 *
 * 오너만 가능 : 가입한 멤버·세션 내보내기(강퇴), 오너 권한 양도
 *   - 구성원 변동과 권한 구조를 바꾸는 작업이라 한 사람(오너)에게만 둔다.
 * 관리 권한(오너 또는 가입이 완료된 정식 멤버) : 밴드 프로필 수정, 멤버·세션 초대와 초대 취소,
 *   초대 링크 발급, 세션 모집 공고 등록·수정·삭제·관리 조회
 *   - 세션(SESSION)은 외부에서 합류한 객원이라 밴드 운영 권한에서 제외한다.
 *
 * 게시물·공연·음원 링크(멤버·세션 모두 가능)와 라이브(정식 멤버) 권한은 각 도메인 서비스가 판정한다.
 * 오너는 항상 정식 멤버로 밴드에 소속되지만(개설·양도 규칙), 데이터 이상에 대비해 관리 권한 판정에서 오너를 따로 인정한다.
 */
@Component
@RequiredArgsConstructor
public class BandPermissionPolicy {

    private final BandMemberRepository bandMemberRepository;

    public boolean isOwner(Band band, Long userId) {
        return band.getOwner().getId().equals(userId);
    }

    public boolean canManage(Band band, Long userId) {
        return isOwner(band, userId)
                || bandMemberRepository.existsByBand_IdAndUser_IdAndStatusAndMemberType(
                        band.getId(), userId, BandMemberStatus.ACCEPTED, BandMemberType.MEMBER);
    }
}
