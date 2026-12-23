package com.umc.bscene.domain.session.service.impl;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.band.policy.BandPermissionPolicy;
import com.umc.bscene.domain.band.repository.BandMemberRepository;
import com.umc.bscene.domain.band.repository.BandRepository;
import com.umc.bscene.domain.session.entity.SessionRecruitment;
import com.umc.bscene.domain.session.entity.SessionRecruitmentView;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.session.enums.SessionRecruitmentSortType;
import com.umc.bscene.domain.session.enums.SkillLevel;
import com.umc.bscene.domain.session.enums.code.error.SessionErrorCode;
import com.umc.bscene.domain.session.exception.SessionException;
import com.umc.bscene.domain.session.repository.SessionRecruitmentInterestRepository;
import com.umc.bscene.domain.session.repository.SessionRecruitmentRepository;
import com.umc.bscene.domain.session.repository.SessionRecruitmentViewRepository;
import com.umc.bscene.domain.session.service.SessionRecruitmentSearchKeywordService;
import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.util.HashSet;

@ExtendWith(MockitoExtension.class)
class SessionRecruitmentQueryServiceImplTest {

    @Mock
    private SessionRecruitmentRepository recruitmentRepository;
    @Mock
    private SessionRecruitmentInterestRepository interestRepository;
    @Mock
    private SessionRecruitmentViewRepository viewRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private SessionRecruitmentSearchKeywordService searchKeywordService;
    @Mock
    private BandRepository bandRepository;
    @Mock
    private BandMemberRepository bandMemberRepository;

    private SessionRecruitmentQueryServiceImpl service;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"-2147483648,1", "-1,1", "0,1", "1,1", "50,50", "51,50", "2147483647,50"})
    void clampsPageSizeAndKeepsLookaheadCursorForBothSorts(int requestedSize, int expectedSize) {
        var items = java.util.stream.LongStream.rangeClosed(1, expectedSize + 1)
                .mapToObj(i -> recruitment(1000L - i)).toList();
        when(recruitmentRepository.findLatestRecruitments(
                any(), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), any(Pageable.class)))
                .thenReturn(items);
        when(recruitmentRepository.findImminentRecruitments(
                any(), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), any(Pageable.class)))
                .thenReturn(items);

        for (var sort : SessionRecruitmentSortType.values()) {
            var response = service.getSessionRecruitments(1L, null, null, null, null, null, sort, null, requestedSize);
            assertThat(response.getSize()).isEqualTo(expectedSize);
            assertThat(response.getContent()).hasSize(expectedSize);
            assertThat(response.getHasNext()).isTrue();
            assertThat(response.getNextCursor()).isEqualTo(items.get(expectedSize - 1).getSessionRecruitmentId());
        }
        var latestPage = ArgumentCaptor.forClass(Pageable.class);
        verify(recruitmentRepository).findLatestRecruitments(
                any(), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), latestPage.capture());
        assertThat(latestPage.getValue().getPageSize()).isEqualTo(expectedSize + 1);
        var imminentPage = ArgumentCaptor.forClass(Pageable.class);
        verify(recruitmentRepository).findImminentRecruitments(
                any(), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), imminentPage.capture());
        assertThat(imminentPage.getValue().getPageSize()).isEqualTo(expectedSize + 1);
    }

    @BeforeEach
    void setUp() {
        service = new SessionRecruitmentQueryServiceImpl(
                recruitmentRepository,
                interestRepository,
                viewRepository,
                userRepository,
                searchKeywordService,
                bandRepository,
                new BandPermissionPolicy(bandMemberRepository)
        );
    }

    @Test
    @DisplayName("모집 공고 목록은 검색어를 정규화하고 다음 커서를 계산한다")
    void getRecruitmentsNormalizesKeywordAndCalculatesCursor() {
        SessionRecruitment first = recruitment(10L);
        SessionRecruitment second = recruitment(9L);
        when(recruitmentRepository.findLatestRecruitments(
                any(), eq(Part.GUITAR), eq(SkillLevel.INTERMEDIATE),
                eq(Genre.HARD_ROCK), eq(Region.SEOUL), eq("기타"),
                eq(null), any(Pageable.class)
        )).thenReturn(List.of(first, second));
        when(interestRepository.findInterestedRecruitmentIds(
                1L, List.of(10L)
        )).thenReturn(Set.of(10L));

        var response = service.getSessionRecruitments(
                1L, Part.GUITAR, SkillLevel.INTERMEDIATE,
                Genre.HARD_ROCK, Region.SEOUL, "  기타  ",
                SessionRecruitmentSortType.LATEST, null, 1
        );

        verify(searchKeywordService).record(1L, "기타");
        assertThat(response.getContent()).hasSize(1);
        assertThat(response.getContent().get(0).getIsInterested()).isTrue();
        assertThat(response.getHasNext()).isTrue();
        assertThat(response.getNextCursor()).isEqualTo(10L);
    }

    @Test
    @DisplayName("정렬값과 크기가 없으면 최신순 10개를 기본값으로 사용한다")
    void getRecruitmentsUsesDefaults() {
        when(recruitmentRepository.findLatestRecruitments(
                any(), eq(null), eq(null), eq(null), eq(null), eq(null),
                eq(null), any(Pageable.class)
        )).thenReturn(List.of());

        var response = service.getSessionRecruitments(
                1L, null, null, null, null,
                " ", null, null, null
        );

        verify(searchKeywordService).record(1L, null);
        assertThat(response.getSize()).isEqualTo(10);
        assertThat(response.getContent()).isEmpty();
        assertThat(response.getHasNext()).isFalse();
        assertThat(response.getNextCursor()).isNull();
    }

    @Test
    @DisplayName("모집 공고 상세 조회 시 기존 조회 기록을 교체한다")
    void getRecruitmentDetailReplacesPreviousView() {
        SessionRecruitment recruitment = recruitment(10L);
        SessionRecruitmentView previousView = SessionRecruitmentView.builder().build();
        User user = User.builder().id(1L).build();
        when(recruitmentRepository
                .findBySessionRecruitmentIdAndDeletedAtIsNull(10L))
                .thenReturn(Optional.of(recruitment));
        when(viewRepository
                .findBySessionRecruitment_SessionRecruitmentIdAndUser_Id(10L, 1L))
                .thenReturn(Optional.of(previousView));
        when(userRepository.getReferenceById(1L)).thenReturn(user);

        var response = service.getSessionRecruitmentDetail(1L, 10L);

        verify(viewRepository).delete(previousView);
        verify(viewRepository).flush();
        ArgumentCaptor<SessionRecruitmentView> captor =
                ArgumentCaptor.forClass(SessionRecruitmentView.class);
        verify(viewRepository).save(captor.capture());
        assertThat(captor.getValue().getSessionRecruitment()).isSameAs(recruitment);
        assertThat(captor.getValue().getUser()).isSameAs(user);
        assertThat(response.getSessionRecruitmentId()).isEqualTo(10L);
        assertThat(response.getBandName()).isEqualTo("테스트 밴드");
    }

    @Test
    @DisplayName("존재하지 않는 모집 공고를 상세 조회하면 실패한다")
    void getRecruitmentDetailFailsWhenNotFound() {
        when(recruitmentRepository
                .findBySessionRecruitmentIdAndDeletedAtIsNull(10L))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getSessionRecruitmentDetail(1L, 10L))
                .isInstanceOf(SessionException.class);
    }

    @Test
    @DisplayName("최근 본 모집 공고를 커서 방식으로 조회한다")
    void getRecentRecruitmentsCalculatesNextCursor() {
        SessionRecruitmentView first = view(30L, recruitment(10L));
        SessionRecruitmentView second = view(29L, recruitment(9L));
        when(viewRepository.findRecentViews(
                eq(1L), eq(null), any(Pageable.class)
        )).thenReturn(List.of(first, second));
        when(interestRepository.findInterestedRecruitmentIds(
                1L, List.of(10L)
        )).thenReturn(Set.of(10L));

        var response = service.getRecentRecruitments(1L, null, 1);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).isInterested()).isTrue();
        assertThat(response.hasNext()).isTrue();
        assertThat(response.nextCursor()).isEqualTo(30L);
        assertThat(response.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("최근 본 공고 조회 크기는 기본 10개이고 최대 50개다")
    void getRecentRecruitmentsUsesDefaultAndMaximumSize() {
        when(viewRepository.findRecentViews(
                eq(1L), eq(null), any(Pageable.class)
        )).thenReturn(List.of());

        var defaultSize = service.getRecentRecruitments(1L, null, null);
        var maximumSize = service.getRecentRecruitments(1L, null, 100);

        assertThat(defaultSize.size()).isEqualTo(10);
        assertThat(maximumSize.size()).isEqualTo(50);
    }

    @Test
    @DisplayName("밴드 소유자는 관리할 모집 공고 목록을 조회할 수 있다")
    void getManagedRecruitmentsSuccess() {
        Band band = band(2L);
        SessionRecruitment first = recruitment(10L);
        SessionRecruitment second = recruitment(9L);
        when(bandRepository.findById(20L)).thenReturn(Optional.of(band));
        when(recruitmentRepository.findManagedRecruitments(
                eq(20L), eq(null), any(Pageable.class)
        )).thenReturn(List.of(first, second));

        var response = service.getManagedRecruitments(
                2L, 20L, null, 1
        );

        assertThat(response.getBandId()).isEqualTo(20L);
        assertThat(response.getContent()).hasSize(1);
        assertThat(response.getHasNext()).isTrue();
        assertThat(response.getNextCursor()).isEqualTo(10L);
    }

    @Test
    @DisplayName("밴드 소유자가 아니면 모집 공고 관리 목록을 조회할 수 없다")
    void getManagedRecruitmentsFailsWithoutPermission() {
        when(bandRepository.findById(20L))
                .thenReturn(Optional.of(band(2L)));

        assertThatThrownBy(() -> service.getManagedRecruitments(
                999L, 20L, null, 10
        ))
                .isInstanceOf(SessionException.class)
                .extracting("baseResponseCode")
                .isEqualTo(SessionErrorCode.BAND_PERMISSION_DENIED);
    }

    @Test
    @DisplayName("밴드 소유자는 모집 공고 수정 정보를 조회할 수 있다")
    void getRecruitmentForEditSuccess() {
        SessionRecruitment recruitment = recruitment(10L);
        when(recruitmentRepository
                .findBySessionRecruitmentIdAndDeletedAtIsNull(10L))
                .thenReturn(Optional.of(recruitment));

        var response = service.getRecruitmentForEdit(2L, 10L);

        assertThat(response.getRecruitmentTitle()).isEqualTo("기타 세션 모집");
        assertThat(response.getPracticePlace()).isEqualTo("서울");
        assertThat(response.getDeadlineAt()).isEqualTo(recruitment.getDeadlineAt());
    }

    @Test
    @DisplayName("밴드 소유자가 아니면 모집 공고 수정 정보를 조회할 수 없다")
    void getRecruitmentForEditFailsWithoutPermission() {
        when(recruitmentRepository
                .findBySessionRecruitmentIdAndDeletedAtIsNull(10L))
                .thenReturn(Optional.of(recruitment(10L)));

        assertThatThrownBy(
                () -> service.getRecruitmentForEdit(999L, 10L)
        )
                .isInstanceOf(SessionException.class)
                .extracting("baseResponseCode")
                .isEqualTo(SessionErrorCode.BAND_PERMISSION_DENIED);
    }

    @Test
    @DisplayName("모집 공고는 생성 후 3일이 되기 전까지만 신규 공고이다")
    void isNewRecruitmentUsesThreeDayBoundary() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 7, 11, 10, 0);

        assertThat(SessionRecruitmentQueryServiceImpl.isNewRecruitment(
                createdAt,
                createdAt.plusDays(3).minusNanos(1)
        )).isTrue();
        assertThat(SessionRecruitmentQueryServiceImpl.isNewRecruitment(
                createdAt,
                createdAt.plusDays(3)
        )).isFalse();
        assertThat(SessionRecruitmentQueryServiceImpl.isNewRecruitment(
                createdAt,
                createdAt.plusDays(4)
        )).isFalse();
    }

    @Test
    @DisplayName("생성 시각이 없으면 신규 공고가 아니다")
    void isNewRecruitmentReturnsFalseWithoutCreatedAt() {
        assertThat(SessionRecruitmentQueryServiceImpl.isNewRecruitment(
                null,
                LocalDateTime.of(2026, 7, 11, 10, 0)
        )).isFalse();
    }

    private SessionRecruitment recruitment(Long id) {
        Band band = band(2L);
        SessionRecruitment recruitment = SessionRecruitment.builder()
                .sessionRecruitmentId(id)
                .band(band)
                .recruitmentTitle("기타 세션 모집")
                .summary("주 1회 합주")
                .content("상세 내용")
                .part(Part.GUITAR)
                .skillLevel(SkillLevel.INTERMEDIATE)
                .genre(Genre.HARD_ROCK)
                .region(Region.SEOUL)
                .practiceSchedule("매주 토요일")
                .practicePlace("서울")
                .deadlineAt(LocalDateTime.now().plusDays(7))
                .qualification("합주 경험")
                .build();
        ReflectionTestUtils.setField(
                recruitment,
                "createdAt",
                LocalDateTime.now().minusDays(1)
        );
        return recruitment;
    }

    private Band band(Long ownerId) {
        return Band.builder()
                .id(20L)
                .owner(User.builder().id(ownerId).build())
                .name("테스트 밴드")
                .genres(new HashSet<>(Set.of(Genre.HARD_ROCK)))
                .regions(new HashSet<>(Set.of(Region.SEOUL)))
                .profileImageUrl("band.jpg")
                .build();
    }

    private SessionRecruitmentView view(
            Long viewId,
            SessionRecruitment recruitment
    ) {
        SessionRecruitmentView view = SessionRecruitmentView.builder()
                .sessionRecruitment(recruitment)
                .user(User.builder().id(1L).build())
                .build();
        ReflectionTestUtils.setField(
                view, "sessionRecruitmentViewId", viewId
        );
        return view;
    }
}
