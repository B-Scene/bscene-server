package com.umc.bscene.domain.band.service;

import com.umc.bscene.global.media.event.MediaReleasedEvent;
import com.umc.bscene.domain.band.dto.BandPushMessage;
import com.umc.bscene.domain.band.dto.FollowerBlock;
import com.umc.bscene.domain.band.dto.request.BandCreateRequest;
import com.umc.bscene.domain.band.dto.request.BandMemberInviteRequest;
import com.umc.bscene.domain.band.dto.request.BandMemberProfileCreateRequest;
import com.umc.bscene.domain.band.dto.request.BandOwnerTransferRequest;
import com.umc.bscene.domain.band.dto.request.BandUpdateRequest;
import com.umc.bscene.domain.band.dto.request.MusicLinkSaveRequest;
import com.umc.bscene.domain.band.dto.response.BandDetailResponse;
import com.umc.bscene.domain.band.dto.response.BandMemberAcceptResponse;
import com.umc.bscene.domain.band.dto.response.BandMemberProfileResponse;
import com.umc.bscene.domain.band.dto.response.BandMemberResponse;
import com.umc.bscene.domain.band.dto.response.BandMemberSearchItem;
import com.umc.bscene.domain.band.dto.response.BandNameCheckResponse;
import com.umc.bscene.domain.band.dto.response.BandProfileResponse;
import com.umc.bscene.domain.band.dto.response.BandPublicMemberProfileResponse;
import com.umc.bscene.domain.band.dto.response.BandResponse;
import com.umc.bscene.domain.band.dto.response.MusicLinkResponse;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.entity.BandCreationRequest;
import com.umc.bscene.domain.band.entity.BandMember;
import com.umc.bscene.domain.band.entity.BandMemberProfile;
import com.umc.bscene.domain.band.entity.MusicLink;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.exception.BandException;
import com.umc.bscene.domain.band.policy.BandPermissionPolicy;
import com.umc.bscene.domain.band.port.FollowPort;
import com.umc.bscene.domain.band.port.NotifyPort;
import com.umc.bscene.domain.band.port.PerformancePort;
import com.umc.bscene.domain.band.port.PostCommentPort;
import com.umc.bscene.domain.band.port.StreamPort;
import com.umc.bscene.domain.band.repository.BandCreationRequestRepository;
import com.umc.bscene.domain.band.repository.BandMemberProfileRepository;
import com.umc.bscene.domain.band.repository.BandMemberRepository;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.band.repository.MusicLinkRepository;
import com.umc.bscene.domain.band.response.code.BandErrorCode;
import com.umc.bscene.domain.search.event.BandChangedEvent;
import com.umc.bscene.domain.stream.exception.StreamException;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.enums.UserStatus;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.global.response.CursorPage;
import com.umc.bscene.global.util.CreationLog;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BandService {

    private final BandRepository bandRepository;
    private final BandCreationRequestRepository bandCreationRequestRepository;
    private final BandMemberRepository bandMemberRepository;
    private final BandMemberProfileRepository bandMemberProfileRepository;
    private final MusicLinkRepository musicLinkRepository;
    private final UserRepository userRepository;
    private final FollowPort followPort;
    private final PerformancePort performancePort;
    private final StreamPort streamPort;
    private final NotifyPort notifyPort;
    private final PostCommentPort postCommentPort;
    private final ApplicationEventPublisher eventPublisher;
    private final BandMemberProfileService bandMemberProfileService;
    private final BandVerifyMessenger bandVerifyMessenger;
    private final BandPermissionPolicy bandPermissionPolicy;

    // 밴드 개설 (요청자가 오너가 됨, 이 밴드에서 사용할 멤버 프로필 선택)
    @Transactional
    public BandResponse createBand(Long ownerId, BandCreateRequest request) {
        // 동명의 검수 중(PENDING) 요청만 중복으로 막는다.
        // ACCEPTED 동명 밴드(더미)는 허용 - 검수 수락 시 기존 밴드를 삭제하고 교체하는 플로우로 이어진다.
        if (bandRepository.existsByNameAndStatus(request.name(), BandStatus.PENDING)) {
            throw new BandException(BandErrorCode.DUPLICATE_BAND_NAME);
        }

        BandMemberProfile bandMemberProfile = resolveOwnerProfile(ownerId, request);

        Band band = Band.builder()
                .owner(userRepository.getReferenceById(ownerId))
                .name(request.name())
                .genres(new HashSet<>(request.genres()))
                .regions(new HashSet<>(request.regions()))
                .profileImageUrl(request.profileImageUrl())
                .description(request.description())
                .status(BandStatus.PENDING)
                .build();

        Band savedBand;
        try {
            savedBand = bandRepository.save(band);
        } catch (DataIntegrityViolationException e) {
            // 위 exists 체크와 INSERT 사이에 동명 PENDING 요청이 먼저 들어온 경우 (name, status) 유니크가 잡아준다
            throw new BandException(BandErrorCode.DUPLICATE_BAND_NAME);
        }

        BandMember ownerMembership = BandMember.builder()
                .band(savedBand)
                .user(userRepository.getReferenceById(ownerId))
                .bandMemberProfile(bandMemberProfile)
                .status(BandMemberStatus.ACCEPTED)
                .build();
        bandMemberRepository.save(ownerMembership);

        BandCreationRequest creationRequest = BandCreationRequest.builder()
                .band(savedBand)
                .requesterId(ownerId)
                .bandName(savedBand.getName())
                .build();
        bandCreationRequestRepository.save(creationRequest);

        // 검색 색인(BandChangedEvent)은 검수 수락 시점에 발행 — PENDING 밴드는 색인하지 않는다
        notifyCreateRequestedAfterCommit(ownerId, savedBand.getName(), savedBand.getId());
        sendVerifyMessageAfterCommit(creationRequest.getId());
        CreationLog.afterCommit(CreationLog.Target.BAND, ownerId, savedBand.getId(), savedBand.getId());

        return BandResponse.from(savedBand);
    }

    // 밴드명 중복 체크 - createBand와 동일 기준(PENDING 중복만 사용 불가)이어야 결과가 어긋나지 않는다
    public BandNameCheckResponse checkBandName(String bandName) {
        boolean available = !bandRepository.existsByNameAndStatus(bandName, BandStatus.PENDING);
        return new BandNameCheckResponse(available);
    }

    // 밴드 프로필 조회 (userId: 조회자 — PENDING 밴드는 소속 멤버에게만 보이므로 필요)
    public BandProfileResponse getBandProfile(Long userId, Long bandId) {
        Band band = getBand(bandId);
        validateVisible(band, userId);

        Long followerCount = followPort.countFollowersByBandId(bandId);
        Long memberCount = bandMemberRepository.countByBand_IdAndStatus(bandId, BandMemberStatus.ACCEPTED);
        Long performanceCount = performancePort.countPerformancesByBandId(bandId);

        return BandProfileResponse.of(band, followerCount, memberCount, performanceCount);
    }

    // 팬모드 밴드 상세 조회 : 밴드 기본 정보 + 팔로우 여부 + 라이브 진행 여부/입장용 라이브 ID
    public BandDetailResponse getBandDetail(Long userId, Long bandId) {
        Band band = getBand(bandId);
        validateVisible(band, userId);

        Long followerCount = followPort.countFollowersByBandId(bandId);
        Long liveId;
        boolean isFollowing = followPort.isFollowing(userId, bandId);
        try {
            liveId = streamPort.findOpenLiveId(bandId).orElse(null);
        } catch (StreamException e) {
            liveId = null;
        }

        return BandDetailResponse.of(band, followerCount, isFollowing, liveId);
    }

    // 밴드 프로필 수정 (오너 또는 정식 멤버)
    @Transactional
    public BandProfileResponse updateBandProfile(
            Long requesterId,
            Long bandId,
            BandUpdateRequest request
    ) {
        Band band = getBand(bandId);
        validateManager(band, requesterId, BandErrorCode.BAND_PERMISSION_DENIED);

        if (request.name() != null
                && !request.name().equals(band.getName())
                // (name, status) 복합 유니크와 같은 기준: 같은 상태의 동명 밴드가 있을 때만 개명 불가
                && bandRepository.existsByNameAndStatus(request.name(), band.getStatus())) {
            throw new BandException(BandErrorCode.DUPLICATE_BAND_NAME);
        }

        if (Boolean.TRUE.equals(request.deleteProfileImage())
                && request.profileImageUrl() != null) {
            throw new BandException(
                    BandErrorCode.INVALID_PROFILE_IMAGE_UPDATE
            );
        }

        String profileImageBefore = band.getProfileImageUrl();
        band.update(
                request.name(),
                request.genres(),
                request.regions(),
                request.profileImageUrl(),
                request.description()
        );

        if (Boolean.TRUE.equals(request.deleteProfileImage())) {
            band.deleteProfileImage();
        }
        MediaReleasedEvent released = MediaReleasedEvent.of(profileImageBefore, band.getProfileImageUrl());
        if (!released.isEmpty()) {
            eventPublisher.publishEvent(released);
        }

        // 검수 중 정보가 바뀌면 Discord 검수 카드도 새 내용으로 갱신 - 운영진이 옛 카드를 보고 승인하는 것 방지
        if (band.isPending()) {
            updateVerifyCardAfterCommit(band.getId());
        }

        // 검색 색인 동기화 (밴드명·장르·지역 변경 시 소속 공연·영상 문서까지 연쇄 재색인됨)
        eventPublisher.publishEvent(new BandChangedEvent(bandId));

        Long followerCount = followPort.countFollowersByBandId(bandId);
        Long memberCount = bandMemberRepository.countByBand_IdAndStatus(bandId, BandMemberStatus.ACCEPTED);
        Long performanceCount = performancePort.countPerformancesByBandId(bandId);

        return BandProfileResponse.of(band, followerCount, memberCount, performanceCount);
    }

    // 밴드 멤버 초대 (오너 또는 정식 멤버)
    @Transactional
    public BandMemberResponse inviteMember(Long requesterId, Long bandId, BandMemberInviteRequest request) {
        Band band = getBand(bandId);
        validateManager(band, requesterId, BandErrorCode.BAND_MEMBER_INVITE_FORBIDDEN);

        // 탈퇴·정지·휴면 계정은 초대 대상이 아니다
        User invitee = userRepository.findById(request.userId())
                .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new BandException(BandErrorCode.INVITEE_NOT_FOUND));

        if (bandMemberRepository.existsByBand_IdAndUser_Id(bandId, invitee.getId())) {
            throw new BandException(BandErrorCode.ALREADY_BAND_MEMBER);
        }

        BandMember bandMember = BandMember.builder()
                .band(band)
                .user(invitee)
                .memberType(request.memberType())
                .build();

        BandMember savedBandMember = bandMemberRepository.save(bandMember);

        notifyMemberAfterCommit(
                invitee.getId(),
                band.getName(),
                savedBandMember.getId(),
                request.memberType()
        );

        return BandMemberResponse.from(savedBandMember);
    }

    // 초대 수락 (이 밴드에서 사용할 멤버 프로필 선택)
    @Transactional
    public BandMemberAcceptResponse acceptInvite(Long userId, Long bandId, BandMemberProfileCreateRequest request) {
        getBand(bandId);

        BandMember bandMember = getBandMember(bandId, userId, BandErrorCode.NOT_INVITED_MEMBER);

        if (bandMember.getStatus() != BandMemberStatus.INVITED) {
            throw new BandException(BandErrorCode.INVITE_ALREADY_PROCESSED);
        }

        BandMemberProfileResponse createdProfile = bandMemberProfileService.createProfile(userId, request);

        BandMemberProfile bandMemberProfile = getOwnBandMemberProfile(createdProfile.id(), userId);

        bandMember.acceptWithProfile(bandMemberProfile);

        return BandMemberAcceptResponse.from(bandMember);
    }

    // 초대 거절 (row 삭제, INVITED 상태에서만 가능)
    @Transactional
    public void rejectInvite(Long userId, Long bandId) {
        BandMember bandMember = getBandMember(bandId, userId, BandErrorCode.BAND_MEMBER_NOT_FOUND);

        if (bandMember.getStatus() != BandMemberStatus.INVITED) {
            throw new BandException(BandErrorCode.ALREADY_ACCEPTED_MEMBER);
        }

        deleteBandMemberAndOrphanProfile(bandMember);
    }

    // 초대 취소 / 밴드 멤버 내보내기
    // 수락 전 초대(INVITED) 취소는 초대와 같은 기준(오너 또는 정식 멤버), 가입한 멤버·세션 내보내기(강퇴)는 오너만
    @Transactional
    public void removeMember(Long requesterId, Long bandId, Long targetUserId) {
        Band band = getBand(bandId);
        // 관리 권한이 없으면 대상 존재 여부(404)를 드러내기 전에 막는다
        validateManager(band, requesterId, BandErrorCode.BAND_PERMISSION_DENIED);

        if (band.getOwner().getId().equals(targetUserId)) {
            throw new BandException(BandErrorCode.CANNOT_REMOVE_OWNER);
        }

        BandMember bandMember = getBandMember(bandId, targetUserId, BandErrorCode.BAND_MEMBER_NOT_FOUND);

        if (bandMember.getStatus() == BandMemberStatus.ACCEPTED) {
            validateOwner(band, requesterId, BandErrorCode.NOT_BAND_OWNER);
        }

        deleteBandMemberAndOrphanProfile(bandMember);
    }

    // 밴드 멤버 목록 조회 (수락한 멤버 + 초대 대기 중인 멤버, PENDING 밴드는 소속 멤버만 조회 가능)
    public List<BandMemberResponse> getMembers(Long userId, Long bandId) {
        Band band = getBand(bandId);
        validateVisible(band, userId);
        validateManager(band, userId, BandErrorCode.BAND_PERMISSION_DENIED);

        return bandMemberRepository.findWithProfileByBand_IdOrderByIdAsc(bandId).stream()
                .map(BandMemberResponse::from)
                .toList();
    }

    // 초대 대상 닉네임 검색
    public List<BandMemberSearchItem> searchInviteTargets(Long userId, Long bandId, String keyword) {
        String normalizedKeyword = validateAndNormalizeSearchKeyword(keyword);

        Band band = getBand(bandId);
        validateManager(band, userId, BandErrorCode.BAND_MEMBER_INVITE_FORBIDDEN);

        // 탈퇴 회원은 이름이 "탈퇴한 사용자"로 바뀌어 남으므로 활동 중인 계정만 후보로 보여준다
        List<User> users = userRepository.findByNameContaining(normalizedKeyword).stream()
                .filter(user -> user.getStatus() == UserStatus.ACTIVE)
                .toList();

        if (users.isEmpty()) {
            return List.of();
        }

        List<Long> userIds = users.stream()
                .map(User::getId)
                .toList();

        Map<Long, BandMemberStatus> statusByUserId =
                bandMemberRepository.findWithUserByBandIdAndUserIdIn(bandId, userIds)
                        .stream()
                        .collect(Collectors.toMap(
                                bandMember -> bandMember.getUser().getId(),
                                BandMember::getStatus
                        ));

        return users.stream()
                .map(user -> {
                    BandMemberStatus bandMemberStatus =
                            statusByUserId.get(user.getId());

                    return new BandMemberSearchItem(
                            user.getId(),
                            user.getName(),
                            bandMemberStatus,
                            bandMemberStatus == null
                    );
                })
                .toList();
    }

    // 음원 링크 조회 (없으면 빈 값 반환, PENDING 밴드는 소속 멤버만 조회 가능)
    public MusicLinkResponse getMusicLink(Long userId, Long bandId) {
        Band band = getBand(bandId);
        validateVisible(band, userId);

        MusicLink musicLink = musicLinkRepository.findByBand_Id(bandId).orElse(null);
        return MusicLinkResponse.from(musicLink);
    }

    // 음원 링크 저장 (등록/수정 upsert, 밴드 멤버만 가능)
    @Transactional
    public MusicLinkResponse saveMusicLink(Long userId, Long bandId, MusicLinkSaveRequest request) {
        Band band = getBand(bandId);
        validateBandMember(band, userId);
        validateEtcMusicLink(request);

        MusicLink musicLink = musicLinkRepository.findByBand_Id(bandId).orElse(null);

        // 기존 링크: 더티체킹
        if (musicLink != null) {
            musicLink.update(
                    request.spotifyUrl(),
                    request.youtubeUrl(),
                    request.soundcloudUrl(),
                    request.etcPlatform(),
                    request.etcUrl(),
                    request.otherUrl()
            );
            return MusicLinkResponse.from(musicLink);
        }

        // 신규 링크: 명시적으로 save
        MusicLink newMusicLink = MusicLink.builder().band(band).build();
        newMusicLink.update(
                request.spotifyUrl(),
                request.youtubeUrl(),
                request.soundcloudUrl(),
                request.etcPlatform(),
                request.etcUrl(),
                request.otherUrl()
        );

        return MusicLinkResponse.from(musicLinkRepository.save(newMusicLink));
    }

    // 밴드 탈퇴
    @Transactional
    public void leaveBand(Long userId, Long bandId) {
        Band band = getBand(bandId);

        if (band.getOwner().getId().equals(userId)) {
            throw new BandException(BandErrorCode.BAND_OWNER_CANNOT_LEAVE);
        }

        BandMember bandMember = getBandMember(bandId, userId, BandErrorCode.BAND_MEMBER_NOT_FOUND);

        if (bandMember.getStatus() != BandMemberStatus.ACCEPTED) {
            throw new BandException(BandErrorCode.BAND_PERMISSION_DENIED);
        }

        deleteBandMemberAndOrphanProfile(bandMember);
    }

    // Owner 양도
    @Transactional
    public void transferOwnership(Long requesterId, Long bandId, BandOwnerTransferRequest request) {
        Band band = getBand(bandId);

        validateOwner(band, requesterId, BandErrorCode.NOT_BAND_OWNER);

        if (band.getOwner().getId().equals(request.newOwnerUserId())) {
            throw new BandException(BandErrorCode.CANNOT_TRANSFER_OWNER_TO_SELF);
        }

        BandMember newOwnerMember = getBandMember(
                bandId,
                request.newOwnerUserId(),
                BandErrorCode.BAND_MEMBER_NOT_FOUND
        );

        if (newOwnerMember.getStatus() != BandMemberStatus.ACCEPTED
                || newOwnerMember.getMemberType() != BandMemberType.MEMBER) {
            throw new BandException(BandErrorCode.INVALID_OWNER_TRANSFER_TARGET);
        }

        band.transferOwnership(newOwnerMember.getUser());
    }

    private Band getBand(Long bandId) {
        return bandRepository.findById(bandId)
                .orElseThrow(() -> new BandException(BandErrorCode.BAND_NOT_FOUND));
    }

    // 검수 중(PENDING) 밴드는 소속 멤버에게만 보인다 — 외부에는 존재하지 않는 밴드로 취급
    private void validateVisible(Band band, Long userId) {
        if (band.isPending()
                && !bandMemberRepository.existsByBand_IdAndUser_IdAndStatus(
                        band.getId(), userId, BandMemberStatus.ACCEPTED)) {
            throw new BandException(BandErrorCode.BAND_NOT_FOUND);
        }
    }

    private BandMember getBandMember(Long bandId, Long userId, BandErrorCode notFoundCode) {
        return bandMemberRepository.findByBand_IdAndUser_Id(bandId, userId)
                .orElseThrow(() -> new BandException(notFoundCode));
    }

    private void updateVerifyCardAfterCommit(Long bandId) {
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        bandVerifyMessenger.updateVerifyMessage(bandId);
                    }
                }
        );
    }

    private void sendVerifyMessageAfterCommit(Long creationRequestId) {
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        bandVerifyMessenger.sendVerifyMessage(creationRequestId);
                    }
                }
        );
    }

    private void notifyCreateRequestedAfterCommit(
            Long requesterId,
            String bandName,
            Long bandId
    ) {
        BandPushMessage message = BandPushMessage.createRequested(bandName, bandId);

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        notifyPort.notify(requesterId, message);
                    }
                }
        );
    }

    private void notifyMemberAfterCommit(
            Long inviteeId,
            String bandName,
            Long bandMemberId,
            BandMemberType memberType
    ) {
        BandPushMessage message = BandPushMessage.memberInvited(
                bandName,
                bandMemberId,
                memberType
        );

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        notifyPort.notify(inviteeId, message);
                    }
                }
        );
    }

    private void validateOwner(Band band, Long userId, BandErrorCode forbiddenCode) {
        if (!bandPermissionPolicy.isOwner(band, userId)) {
            throw new BandException(forbiddenCode);
        }
    }

    // 오너 또는 가입이 완료된 정식 멤버
    private void validateManager(Band band, Long userId, BandErrorCode forbiddenCode) {
        if (!bandPermissionPolicy.canManage(band, userId)) {
            throw new BandException(forbiddenCode);
        }
    }

    // 오너 프로필: 기존 프로필 선택(bandMemberProfileId) 또는 새 프로필 입력(ownerProfile) 중 정확히 하나
    private BandMemberProfile resolveOwnerProfile(Long ownerId, BandCreateRequest request) {
        boolean hasExisting = request.bandMemberProfileId() != null;
        boolean hasNew = request.ownerProfile() != null;

        if (hasExisting == hasNew) {
            throw new BandException(BandErrorCode.INVALID_OWNER_PROFILE_INPUT);
        }

        return hasExisting
                ? getOwnBandMemberProfile(request.bandMemberProfileId(), ownerId)
                : bandMemberProfileService.createProfileEntity(ownerId, request.ownerProfile());
    }

    private BandMemberProfile getOwnBandMemberProfile(Long bandMemberProfileId, Long userId) {
        BandMemberProfile bandMemberProfile = bandMemberProfileRepository.findById(bandMemberProfileId)
                .orElseThrow(() -> new BandException(BandErrorCode.BAND_MEMBER_PROFILE_NOT_FOUND));

        if (!bandMemberProfile.getUser().getId().equals(userId)) {
            throw new BandException(BandErrorCode.NOT_OWN_BAND_MEMBER_PROFILE);
        }

        return bandMemberProfile;
    }

    private void validateBandMember(Band band, Long userId) {
        if (!bandMemberRepository.existsByBand_IdAndUser_IdAndStatus(band.getId(), userId, BandMemberStatus.ACCEPTED)) {
            throw new BandException(BandErrorCode.NOT_BAND_MEMBER);
        }
    }

    // etcPlatform과 etcUrl은 함께 있거나 함께 없어야 함
    private void validateEtcMusicLink(MusicLinkSaveRequest request) {
        boolean hasEtcPlatform = request.etcPlatform() != null;
        boolean hasEtcUrl = request.etcUrl() != null && !request.etcUrl().isBlank();

        if (hasEtcPlatform != hasEtcUrl) {
            throw new BandException(BandErrorCode.INVALID_ETC_MUSIC_LINK);
        }
    }

    // 팬에게 공개할 정식 밴드 구성원 프로필 조회 (PENDING 밴드는 소속 멤버만 조회 가능)
    public List<BandPublicMemberProfileResponse> getPublicMemberProfiles(Long userId, Long bandId) {
        Band band = getBand(bandId);
        validateVisible(band, userId);

        return bandMemberRepository.findPublicBandMembers(
                        bandId,
                        BandMemberStatus.ACCEPTED,
                        BandMemberType.MEMBER
                ).stream()
                .map(bandMember -> BandPublicMemberProfileResponse.from(
                        bandMember,
                        band.getOwner().getId().equals(bandMember.getUser().getId())
                ))
                .toList();
    }

    private String validateAndNormalizeSearchKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            throw new BandException(BandErrorCode.INVALID_MEMBER_SEARCH_KEYWORD);
        }

        return keyword.strip();
    }

    private void deleteBandMemberAndOrphanProfile(BandMember bandMember) {
        BandMemberProfile bandMemberProfile = bandMember.getBandMemberProfile();

        // 밴드 명의로 남긴 댓글은 멤버 자격이 사라질 때 함께 삭제
        // (아래 고아 프로필 삭제가 댓글의 FK 참조로 실패하는 것 방지 포함)
        postCommentPort.deleteBandComments(bandMember.getBand().getId(), bandMember.getUser().getId());

        bandMemberRepository.delete(bandMember);

        if (bandMemberProfile == null) {
            return;
        }

        bandMemberRepository.flush();

        if (!bandMemberRepository.existsByBandMemberProfile_Id(bandMemberProfile.getId())) {
            bandMemberProfileRepository.delete(bandMemberProfile);
        }
    }

    // 밴드모드 팔로워 목록 조회 : 현재 활성화된 멤버 프로필이 소속된 밴드의 팔로워를 커서 페이징으로 반환
    public CursorPage<FollowerBlock> findPagedMyFollowers(Long userId, Long cursor, Integer size) {
        List<Long> bandIds = bandRepository.findBandIdsByActiveProfile(
                userId,
                BandMemberType.MEMBER,
                BandMemberStatus.ACCEPTED
        );

        if (bandIds.isEmpty()) {
            throw new BandException(BandErrorCode.BAND_MODE_REQUIRED);
        }

        return followPort.findPagedMyBandFollowers(bandIds.getFirst(), cursor, size);
    }
}
