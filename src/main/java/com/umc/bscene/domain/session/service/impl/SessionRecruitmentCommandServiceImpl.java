package com.umc.bscene.domain.session.service.impl;

import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.entity.BandMember;
import com.umc.bscene.domain.band.exception.BandException;
import com.umc.bscene.domain.band.policy.BandPermissionPolicy;
import com.umc.bscene.domain.band.repository.BandMemberRepository;
import com.umc.bscene.domain.band.response.code.BandErrorCode;
import com.umc.bscene.domain.session.dto.recruitment.request.SessionRecruitmentCreateRequest;
import com.umc.bscene.domain.session.dto.recruitment.request.SessionRecruitmentUpdateRequest;
import com.umc.bscene.domain.session.dto.recruitment.response.SessionRecruitmentCreateResponse;
import com.umc.bscene.domain.session.entity.SessionRecruitment;
import com.umc.bscene.domain.session.enums.code.error.SessionErrorCode;
import com.umc.bscene.domain.session.exception.SessionException;
import com.umc.bscene.domain.session.repository.SessionRecruitmentRepository;
import com.umc.bscene.domain.session.service.SessionRecruitmentCommandService;
import com.umc.bscene.global.util.CreationLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional
public class SessionRecruitmentCommandServiceImpl implements SessionRecruitmentCommandService {

    private final SessionRecruitmentRepository sessionRecruitmentRepository;
    private final BandMemberRepository bandMemberRepository;
    private final BandPermissionPolicy bandPermissionPolicy;

    @Override
    public SessionRecruitmentCreateResponse createSessionRecruitment(
            Long userId,
            SessionRecruitmentCreateRequest request
    ) {
        BandMember bandMember = bandMemberRepository.findById(request.getBandMemberId())
                .orElseThrow(() -> new BandException(BandErrorCode.BAND_MEMBER_NOT_FOUND));

        Band band = bandMember.getBand();
        validateBandManager(band, userId);
        // 검수 중(PENDING)엔 활동 생성 불가 - 모집 FK가 생기면 검수 거절(밴드 삭제)이 불가능해짐
        if (band.isPending()) {
            throw new BandException(BandErrorCode.BAND_NOT_VERIFIED);
        }
        validateDeadlineAt(request.getDeadlineAt());

        SessionRecruitment recruitment = SessionRecruitment.builder()
                .band(band)
                .recruitmentTitle(request.getRecruitmentTitle())
                .summary(request.getSummary())
                .content(request.getContent())
                .part(request.getPart())
                .skillLevel(request.getSkillLevel())
                .genre(request.getGenre())
                .region(request.getRegion())
                .practiceSchedule(request.getPracticeSchedule())
                .practicePlace(request.getPracticePlace())
                .deadlineAt(request.getDeadlineAt())
                .qualification(request.getQualification())
                .build();

        SessionRecruitment savedRecruitment = sessionRecruitmentRepository.save(recruitment);
        CreationLog.afterCommit(CreationLog.Target.SESSION_RECRUITMENT, userId, savedRecruitment.getSessionRecruitmentId(), band.getId());

        return SessionRecruitmentCreateResponse.from(savedRecruitment);
    }

    @Override
    public SessionRecruitmentCreateResponse updateSessionRecruitment(
            Long userId,
            Long sessionRecruitmentId,
            SessionRecruitmentUpdateRequest request
    ) {
        SessionRecruitment recruitment = sessionRecruitmentRepository
                .findBySessionRecruitmentIdAndDeletedAtIsNull(sessionRecruitmentId)
                .orElseThrow(() -> new SessionException(SessionErrorCode.SESSION_RECRUITMENT_NOT_FOUND));

        Band band = recruitment.getBand();

        validateBandManager(band, userId);

        validateDeadlineAt(request.getDeadlineAt());

        recruitment.update(
                request.getRecruitmentTitle(),
                request.getSummary(),
                request.getContent(),
                request.getPart(),
                request.getSkillLevel(),
                request.getGenre(),
                request.getRegion(),
                request.getPracticeSchedule(),
                request.getPracticePlace(),
                request.getDeadlineAt(),
                request.getQualification()
        );

        return SessionRecruitmentCreateResponse.from(recruitment);
    }

    @Override
    public void deleteSessionRecruitment(
            Long userId,
            Long sessionRecruitmentId
    ) {
        SessionRecruitment recruitment = sessionRecruitmentRepository
                .findBySessionRecruitmentIdAndDeletedAtIsNull(sessionRecruitmentId)
                .orElseThrow(() -> new SessionException(SessionErrorCode.SESSION_RECRUITMENT_NOT_FOUND));

        Band band = recruitment.getBand();

        validateBandManager(band, userId);

        recruitment.delete();
    }

    private void validateDeadlineAt(LocalDateTime deadlineAt) {
        if (!deadlineAt.isAfter(LocalDateTime.now())) {
            throw new SessionException(SessionErrorCode.INVALID_SESSION_RECRUITMENT_DEADLINE);
        }
    }

    // 모집 공고는 밴드 단위 자원 - 오너 또는 정식 멤버면 관리 가능
    private void validateBandManager(Band band, Long userId) {
        if (!bandPermissionPolicy.canManage(band, userId)) {
            throw new SessionException(SessionErrorCode.BAND_PERMISSION_DENIED);
        }
    }
}
