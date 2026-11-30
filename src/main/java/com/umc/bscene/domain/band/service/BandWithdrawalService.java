package com.umc.bscene.domain.band.service;

import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.entity.BandMember;
import com.umc.bscene.domain.band.entity.BandMemberProfile;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import com.umc.bscene.domain.band.port.PostCommentPort;
import com.umc.bscene.domain.band.port.SessionPort;
import com.umc.bscene.domain.band.port.StreamPort;
import com.umc.bscene.domain.band.repository.BandInviteLinkRepository;
import com.umc.bscene.domain.band.repository.BandMemberProfileRepository;
import com.umc.bscene.domain.band.repository.BandMemberRepository;
import com.umc.bscene.domain.band.repository.BandRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * 회원 탈퇴 시 밴드 도메인 정리.
 *
 * 1) 오너인 밴드
 *    - 가장 먼저 합류한 정식 멤버(ACCEPTED, MEMBER)에게 오너 권한을 넘긴다.
 *    - 넘길 사람이 없고 검수 중(PENDING)이면 밴드를 삭제한다 (공개 전이라 활동 데이터가 없다).
 *      검수 삭제 경로가 거절하는 라이브 이력이 남아 있으면(과거 데이터) 삭제하지 않고 아래처럼 운영만 멈춘다
 *      — 삭제 경로의 예외는 탈퇴 트랜잭션 전체를 롤백시키므로 미리 갈라 탈퇴가 막히지 않게 한다.
 *    - 넘길 사람이 없는 공개(ACCEPTED) 밴드는 게시물·공연·라이브 기록을 남긴 채 운영만 멈춘다.
 *      초대 링크·수락 전 초대·진행 중 모집 공고를 정리하고, 오너는 익명화된 탈퇴 회원으로 남는다.
 * 2) 모든 소속(초대 대기 포함)을 지우고, 그 밴드에 밴드 명의로 쓴 댓글도 함께 지운다 (밴드 탈퇴와 같은 규칙).
 * 3) 탈퇴자의 멤버 프로필은 전부 삭제한다 (프로필 명의 댓글 선삭제 후).
 */
@Service
@RequiredArgsConstructor
public class BandWithdrawalService {

    private final BandRepository bandRepository;
    private final BandMemberRepository bandMemberRepository;
    private final BandMemberProfileRepository bandMemberProfileRepository;
    private final BandInviteLinkRepository bandInviteLinkRepository;
    private final BandVerifyService bandVerifyService;
    private final PostCommentPort postCommentPort;
    private final SessionPort sessionPort;
    private final StreamPort streamPort;

    @Transactional
    public void withdraw(Long userId) {
        for (Band band : bandRepository.findAllByOwner_Id(userId)) {
            handOverOwnership(band, userId);
        }
        // 오너 이전(UPDATE)이 아래 벌크 연산·조회보다 먼저 반영되도록 내보낸다
        bandRepository.flush();

        removeMemberships(userId);
        removeProfiles(userId);
    }

    private void handOverOwnership(Band band, Long userId) {
        Optional<BandMember> successor = bandMemberRepository
                .findFirstByBand_IdAndStatusAndMemberTypeAndUser_IdNotOrderByIdAsc(
                        band.getId(), BandMemberStatus.ACCEPTED, BandMemberType.MEMBER, userId);

        if (successor.isPresent()) {
            band.transferOwnership(successor.get().getUser());
            return;
        }

        if (band.isPending() && !streamPort.hasLiveHistory(band.getId())) {
            bandVerifyService.discardByOwnerWithdrawal(band);
            return;
        }

        bandInviteLinkRepository.deleteByBand_Id(band.getId());
        bandMemberRepository.deleteByBand_IdAndStatus(band.getId(), BandMemberStatus.INVITED);
        sessionPort.closeRecruitmentsOfBand(band.getId());
    }

    private void removeMemberships(Long userId) {
        List<BandMember> memberships = bandMemberRepository.findAllByUser_Id(userId);
        for (BandMember membership : memberships) {
            postCommentPort.deleteBandComments(membership.getBand().getId(), userId);
        }
        bandMemberRepository.deleteAll(memberships);
        // 멤버십이 프로필을 FK로 참조하므로 프로필 삭제 전에 반영
        bandMemberRepository.flush();
    }

    private void removeProfiles(Long userId) {
        List<BandMemberProfile> profiles = bandMemberProfileRepository.findAllByUser_Id(userId);
        for (BandMemberProfile profile : profiles) {
            postCommentPort.deleteCommentsByProfileId(profile.getId());
        }
        bandMemberProfileRepository.deleteAll(profiles);
    }
}
