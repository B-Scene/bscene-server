package com.umc.bscene.domain.band.service;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.enums.BandMemberStatus;
import com.umc.bscene.domain.band.enums.BandMemberType;
import com.umc.bscene.domain.band.enums.BandStatus;
import com.umc.bscene.domain.band.port.PostCommentPort;
import com.umc.bscene.domain.band.port.SessionPort;
import com.umc.bscene.domain.band.port.StreamPort;
import com.umc.bscene.domain.band.repository.BandInviteLinkRepository;
import com.umc.bscene.domain.band.repository.BandMemberProfileRepository;
import com.umc.bscene.domain.band.repository.BandMemberRepository;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.util.HashSet;
import java.util.Set;

@ExtendWith(MockitoExtension.class)
class BandWithdrawalServiceTest {

    private static final Long USER_ID = 1L;
    private static final Long BAND_ID = 10L;

    @Mock
    private BandRepository bandRepository;
    @Mock
    private BandMemberRepository bandMemberRepository;
    @Mock
    private BandMemberProfileRepository bandMemberProfileRepository;
    @Mock
    private BandInviteLinkRepository bandInviteLinkRepository;
    @Mock
    private BandVerifyService bandVerifyService;
    @Mock
    private PostCommentPort postCommentPort;
    @Mock
    private SessionPort sessionPort;
    @Mock
    private StreamPort streamPort;

    private BandWithdrawalService service;

    @BeforeEach
    void setUp() {
        service = new BandWithdrawalService(bandRepository, bandMemberRepository, bandMemberProfileRepository,
                bandInviteLinkRepository, bandVerifyService, postCommentPort, sessionPort, streamPort);
        when(bandMemberRepository.findAllByUser_Id(USER_ID)).thenReturn(List.of());
        when(bandMemberProfileRepository.findAllByUser_Id(USER_ID)).thenReturn(List.of());
    }

    @Test
    void 넘겨받을_정식_멤버가_없는_검수_중_밴드는_검수_삭제_경로로_정리한다() {
        Band pending = band(BandStatus.PENDING);
        givenOwnedBandWithoutSuccessor(pending);
        when(streamPort.hasLiveHistory(BAND_ID)).thenReturn(false);

        service.withdraw(USER_ID);

        verify(bandVerifyService).discardByOwnerWithdrawal(pending);
        verify(sessionPort, never()).closeRecruitmentsOfBand(anyLong());
    }

    @Test
    void 라이브_이력이_남은_검수_중_밴드는_삭제하지_않고_운영만_멈춘다() {
        Band pending = band(BandStatus.PENDING);
        givenOwnedBandWithoutSuccessor(pending);
        when(streamPort.hasLiveHistory(BAND_ID)).thenReturn(true);

        service.withdraw(USER_ID);

        verify(bandVerifyService, never()).discardByOwnerWithdrawal(any());
        verify(bandInviteLinkRepository).deleteByBand_Id(BAND_ID);
        verify(bandMemberRepository).deleteByBand_IdAndStatus(BAND_ID, BandMemberStatus.INVITED);
        verify(sessionPort).closeRecruitmentsOfBand(BAND_ID);
    }

    @Test
    void 넘겨받을_정식_멤버가_없는_공개_밴드는_삭제하지_않고_운영만_멈춘다() {
        Band accepted = band(BandStatus.ACCEPTED);
        givenOwnedBandWithoutSuccessor(accepted);

        service.withdraw(USER_ID);

        verify(bandVerifyService, never()).discardByOwnerWithdrawal(any());
        verify(streamPort, never()).hasLiveHistory(anyLong());
        verify(sessionPort).closeRecruitmentsOfBand(BAND_ID);
    }

    private void givenOwnedBandWithoutSuccessor(Band band) {
        when(bandRepository.findAllByOwner_Id(USER_ID)).thenReturn(List.of(band));
        when(bandMemberRepository.findFirstByBand_IdAndStatusAndMemberTypeAndUser_IdNotOrderByIdAsc(
                BAND_ID, BandMemberStatus.ACCEPTED, BandMemberType.MEMBER, USER_ID)).thenReturn(Optional.empty());
    }

    private static Band band(BandStatus status) {
        return Band.builder()
                .id(BAND_ID)
                .owner(User.builder().id(USER_ID).build())
                .name("밴드")
                .genres(new HashSet<>(Set.of(Genre.INDIE)))
                .regions(new HashSet<>(Set.of(Region.SEOUL)))
                .status(status)
                .build();
    }
}
