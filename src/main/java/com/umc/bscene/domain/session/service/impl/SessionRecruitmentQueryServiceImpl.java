package com.umc.bscene.domain.session.service.impl;

import com.umc.bscene.domain.session.dto.recruitment.response.SessionRecruitmentDetailResponse;
import com.umc.bscene.domain.session.dto.recruitment.response.SessionRecruitmentListItemResponse;
import com.umc.bscene.domain.session.dto.recruitment.response.SessionRecruitmentListResponse;
import com.umc.bscene.domain.session.dto.recruitment.response.RecentRecruitmentItemResponse;
import com.umc.bscene.domain.session.dto.recruitment.response.RecentRecruitmentListResponse;
import com.umc.bscene.domain.session.dto.recruitment.response.ManagedRecruitmentItemResponse;
import com.umc.bscene.domain.session.dto.recruitment.response.ManagedRecruitmentListResponse;
import com.umc.bscene.domain.session.dto.recruitment.response.SessionRecruitmentEditResponse;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.band.exception.BandException;
import com.umc.bscene.domain.band.policy.BandPermissionPolicy;
import com.umc.bscene.domain.band.response.code.BandErrorCode;
import com.umc.bscene.domain.session.entity.SessionRecruitmentView;
import com.umc.bscene.domain.session.entity.SessionRecruitment;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.session.enums.SkillLevel;
import com.umc.bscene.domain.session.enums.SessionRecruitmentSortType;
import com.umc.bscene.domain.session.enums.code.error.SessionErrorCode;
import com.umc.bscene.domain.session.exception.SessionException;
import com.umc.bscene.domain.session.repository.SessionRecruitmentRepository;
import com.umc.bscene.domain.session.repository.SessionRecruitmentInterestRepository;
import com.umc.bscene.domain.session.repository.SessionRecruitmentViewRepository;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.domain.session.service.SessionRecruitmentQueryService;
import com.umc.bscene.domain.session.service.SessionRecruitmentSearchKeywordService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SessionRecruitmentQueryServiceImpl implements SessionRecruitmentQueryService {

    private final SessionRecruitmentRepository sessionRecruitmentRepository;
    private final SessionRecruitmentInterestRepository interestRepository;
    private final SessionRecruitmentViewRepository viewRepository;
    private final UserRepository userRepository;
    private final SessionRecruitmentSearchKeywordService searchKeywordService;
    private final BandRepository bandRepository;
    private final BandPermissionPolicy bandPermissionPolicy;

    @Override
    @Transactional
    public SessionRecruitmentListResponse getSessionRecruitments(
            Long userId,
            Part part,
            SkillLevel skillLevel,
            Genre genre,
            Region region,
            String keyword,
            SessionRecruitmentSortType sort,
            Long cursorId,
            Integer size
    ) {
        int pageSize = size == null ? 10 : Math.max(1, Math.min(size, 50));
        PageRequest pageRequest = PageRequest.of(0, pageSize + 1);
        LocalDateTime now = LocalDateTime.now();

        String normalizedKeyword = keyword == null || keyword.isBlank()
                ? null
                : keyword.trim();
        searchKeywordService.record(userId, normalizedKeyword);

        SessionRecruitmentSortType sortType = sort == null
                ? SessionRecruitmentSortType.LATEST
                : sort;
        List<SessionRecruitment> recruitments = switch (sortType) {
            case LATEST -> sessionRecruitmentRepository.findLatestRecruitments(
                    now, part, skillLevel, genre, region, normalizedKeyword, cursorId, pageRequest
            );
            case IMMINENT -> sessionRecruitmentRepository.findImminentRecruitments(
                    now, part, skillLevel, genre, region, normalizedKeyword, cursorId, pageRequest
            );
        };

        boolean hasNext = recruitments.size() > pageSize;

        List<SessionRecruitment> slicedRecruitments = hasNext
                ? recruitments.subList(0, pageSize)
                : recruitments;

        List<Long> recruitmentIds = slicedRecruitments.stream()
                .map(SessionRecruitment::getSessionRecruitmentId)
                .toList();
        Set<Long> interestedIds = recruitmentIds.isEmpty()
                ? Set.of()
                : interestRepository.findInterestedRecruitmentIds(userId, recruitmentIds);

        List<SessionRecruitmentListItemResponse> content = slicedRecruitments.stream()
                .map(recruitment -> toListItemResponse(recruitment, now, interestedIds))
                .toList();

        Long nextCursor = hasNext && !slicedRecruitments.isEmpty()
                ? slicedRecruitments.get(slicedRecruitments.size() - 1).getSessionRecruitmentId()
                : null;

        return SessionRecruitmentListResponse.builder()
                .content(content)
                .size(pageSize)
                .nextCursor(nextCursor)
                .hasNext(hasNext)
                .build();
    }

    // 세션 모집 공고 상세 조회
    @Override
    @Transactional
    public SessionRecruitmentDetailResponse getSessionRecruitmentDetail(
            Long userId,
            Long recruitmentId
    ) {

        SessionRecruitment recruitment = sessionRecruitmentRepository
                .findBySessionRecruitmentIdAndDeletedAtIsNull(recruitmentId)
                .orElseThrow(() -> new SessionException(SessionErrorCode.SESSION_RECRUITMENT_NOT_FOUND));

        viewRepository
                .findBySessionRecruitment_SessionRecruitmentIdAndUser_Id(recruitmentId, userId)
                .ifPresent(viewRepository::delete);
        viewRepository.flush();
        viewRepository.save(SessionRecruitmentView.builder()
                .sessionRecruitment(recruitment)
                .user(userRepository.getReferenceById(userId))
                .build());

        return SessionRecruitmentDetailResponse.builder()
                .sessionRecruitmentId(recruitment.getSessionRecruitmentId())
                .isNew(isNewRecruitment(recruitment.getCreatedAt(), LocalDateTime.now()))
                .recruitmentTitle(recruitment.getRecruitmentTitle())
                .deadlineAt(recruitment.getDeadlineAt())
                .dDay(calculateDDay(recruitment.getDeadlineAt().toLocalDate()))

                // 모집 상세 정보
                .content(recruitment.getContent())
                .part(recruitment.getPart().getDescription())
                .skillLevel(recruitment.getSkillLevel().getDescription())
                .genre(recruitment.getGenre().getName())
                .region(recruitment.getRegion())
                .practiceSchedule(recruitment.getPracticeSchedule())
                .practicePlace(recruitment.getPracticePlace())
                .qualification(recruitment.getQualification())

                // 밴드 프로필 정보
                .bandId(recruitment.getBand().getId())
                .bandName(recruitment.getBand().getName())
                .bandProfileImageUrl(recruitment.getBand().getProfileImageUrl())
                .bandGenres(recruitment.getBand().getGenreNames())
                .bandRegions(recruitment.getBand().getRegionNames())
                .build();
    }

    private SessionRecruitmentListItemResponse toListItemResponse(
            SessionRecruitment recruitment,
            LocalDateTime now,
            Set<Long> interestedIds
    ) {
        return SessionRecruitmentListItemResponse.builder()
                .sessionRecruitmentId(recruitment.getSessionRecruitmentId())
                .bandId(recruitment.getBand().getId())
                .recruitmentTitle(recruitment.getRecruitmentTitle())
                .bandName(recruitment.getBand().getName())
                .bandGenres(recruitment.getBand().getGenreNames())
                .bandRegions(recruitment.getBand().getRegionNames())
                .postedAgo(calculatePostedAgo(recruitment.getCreatedAt(), now))
                .summary(recruitment.getSummary())
                .part(recruitment.getPart())
                .skillLevel(recruitment.getSkillLevel())
                .dDay(calculateDDay(recruitment.getDeadlineAt().toLocalDate()))
                .isNew(isNewRecruitment(recruitment.getCreatedAt(), now))
                .isInterested(interestedIds.contains(recruitment.getSessionRecruitmentId()))
                .build();
    }

    @Override
    public RecentRecruitmentListResponse getRecentRecruitments(
            Long userId,
            Long cursorId,
            Integer size
    ) {
        int pageSize = size == null ? 10 : Math.max(1, Math.min(size, 50));
        List<SessionRecruitmentView> views = viewRepository.findRecentViews(
                userId, cursorId, PageRequest.of(0, pageSize + 1)
        );
        boolean hasNext = views.size() > pageSize;
        List<SessionRecruitmentView> sliced = hasNext
                ? views.subList(0, pageSize)
                : views;
        List<Long> recruitmentIds = sliced.stream()
                .map(view -> view.getSessionRecruitment().getSessionRecruitmentId())
                .toList();
        Set<Long> interestedIds = recruitmentIds.isEmpty()
                ? Set.of()
                : interestRepository.findInterestedRecruitmentIds(userId, recruitmentIds);
        List<RecentRecruitmentItemResponse> content = sliced.stream()
                .map(view -> RecentRecruitmentItemResponse.from(
                        view,
                        interestedIds.contains(
                                view.getSessionRecruitment().getSessionRecruitmentId()
                        )
                ))
                .toList();
        Long nextCursor = hasNext && !sliced.isEmpty()
                ? sliced.get(sliced.size() - 1).getSessionRecruitmentViewId()
                : null;
        return new RecentRecruitmentListResponse(
                content, pageSize, nextCursor, hasNext
        );
    }

    @Override
    public ManagedRecruitmentListResponse getManagedRecruitments(
            Long userId, Long bandId, Long cursorId, Integer size
    ) {
        Band band = bandRepository.findById(bandId)
                .orElseThrow(() -> new BandException(BandErrorCode.BAND_NOT_FOUND));
        if (!bandPermissionPolicy.canManage(band, userId)) {
            throw new SessionException(SessionErrorCode.BAND_PERMISSION_DENIED);
        }

        int pageSize = size == null ? 10 : Math.max(1, Math.min(size, 50));
        List<SessionRecruitment> recruitments = sessionRecruitmentRepository
                .findManagedRecruitments(bandId, cursorId, PageRequest.of(0, pageSize + 1));
        boolean hasNext = recruitments.size() > pageSize;
        List<SessionRecruitment> sliced = hasNext
                ? recruitments.subList(0, pageSize) : recruitments;
        LocalDateTime now = LocalDateTime.now();
        List<ManagedRecruitmentItemResponse> content = sliced.stream()
                .map(recruitment -> ManagedRecruitmentItemResponse.builder()
                        .sessionRecruitmentId(recruitment.getSessionRecruitmentId())
                        .dDay(calculateDDay(recruitment.getDeadlineAt().toLocalDate()))
                        .recruitmentTitle(recruitment.getRecruitmentTitle())
                        .bandName(band.getName())
                        .bandGenres(band.getGenreNames())
                        .bandRegions(band.getRegionNames())
                        .postedAgo(calculatePostedAgo(recruitment.getCreatedAt(), now))
                        .summary(recruitment.getSummary())
                        .build())
                .toList();
        Long nextCursor = hasNext && !sliced.isEmpty()
                ? sliced.get(sliced.size() - 1).getSessionRecruitmentId() : null;

        return ManagedRecruitmentListResponse.builder()
                .bandId(band.getId())
                .bandName(band.getName())
                .bandProfileImageUrl(band.getProfileImageUrl())
                .content(content)
                .size(pageSize)
                .nextCursor(nextCursor)
                .hasNext(hasNext)
                .build();
    }

    @Override
    public SessionRecruitmentEditResponse getRecruitmentForEdit(
            Long userId,
            Long recruitmentId
    ) {
        SessionRecruitment recruitment = sessionRecruitmentRepository
                .findBySessionRecruitmentIdAndDeletedAtIsNull(recruitmentId)
                .orElseThrow(() -> new SessionException(
                        SessionErrorCode.SESSION_RECRUITMENT_NOT_FOUND
                ));
        if (!bandPermissionPolicy.canManage(recruitment.getBand(), userId)) {
            throw new SessionException(SessionErrorCode.BAND_PERMISSION_DENIED);
        }

        return SessionRecruitmentEditResponse.builder()
                .recruitmentTitle(recruitment.getRecruitmentTitle())
                .summary(recruitment.getSummary())
                .content(recruitment.getContent())
                .part(recruitment.getPart().getDescription())
                .skillLevel(recruitment.getSkillLevel().getDescription())
                .genre(recruitment.getGenre().getName())
                .region(recruitment.getRegion().getName())
                .practiceSchedule(recruitment.getPracticeSchedule())
                .practicePlace(recruitment.getPracticePlace())
                .deadlineAt(recruitment.getDeadlineAt())
                .qualification(recruitment.getQualification())
                .build();
    }

    static boolean isNewRecruitment(LocalDateTime createdAt, LocalDateTime now) {
        return createdAt != null && now.isBefore(createdAt.plusDays(3));
    }

    private Long calculateDDay(LocalDate deadlineDate) {
        return ChronoUnit.DAYS.between(LocalDate.now(), deadlineDate);
    }

    private Long calculatePostedAgo(LocalDateTime createdAt, LocalDateTime now) {
        return Math.max(0, ChronoUnit.DAYS.between(
                createdAt.toLocalDate(),
                now.toLocalDate()
        ));
    }
}
