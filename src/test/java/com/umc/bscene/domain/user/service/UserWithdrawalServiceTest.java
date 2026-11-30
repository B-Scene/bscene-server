package com.umc.bscene.domain.user.service;

import com.umc.bscene.domain.user.entity.User;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import com.umc.bscene.domain.user.exception.UserException;
import com.umc.bscene.domain.user.repository.FanProfileRepository;
import com.umc.bscene.domain.user.repository.UserAvailableModesRepository;
import com.umc.bscene.domain.user.repository.UserBlockRepository;
import com.umc.bscene.domain.user.repository.UserGenresRepository;
import com.umc.bscene.domain.user.repository.UserRegionsRepository;
import com.umc.bscene.domain.user.repository.UserRepository;
import com.umc.bscene.domain.user.response.code.UserErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserWithdrawalServiceTest {

    private static final Long USER_ID = 1L;

    @Mock
    private UserRepository userRepository;
    @Mock
    private FanProfileRepository fanProfileRepository;
    @Mock
    private UserGenresRepository userGenresRepository;
    @Mock
    private UserRegionsRepository userRegionsRepository;
    @Mock
    private UserAvailableModesRepository userAvailableModesRepository;
    @Mock
    private UserBlockRepository userBlockRepository;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    private UserWithdrawalService service;

    @BeforeEach
    void setUp() {
        service = new UserWithdrawalService(userRepository, fanProfileRepository, userGenresRepository,
                userRegionsRepository, userAvailableModesRepository, userBlockRepository, eventPublisher);
    }

    @Test
    void 이미_탈퇴한_계정이면_정리를_다시_하지_않는다() {
        User withdrawn = User.builder().id(USER_ID).name("이름").build();
        withdrawn.withdraw();
        when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(withdrawn));

        assertThatThrownBy(() -> service.withdraw(USER_ID))
                .isInstanceOf(UserException.class)
                .extracting("baseResponseCode")
                .isEqualTo(UserErrorCode.ALREADY_WITHDRAWN);

        verify(eventPublisher, never()).publishEvent(any(Object.class));
        verifyNoInteractions(fanProfileRepository, userBlockRepository);
    }

    @Test
    void 도메인_리스너가_탈퇴를_막으면_사용자_데이터를_건드리지_않는다() {
        User user = User.builder().id(USER_ID).name("이름").build();
        when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(user));
        RuntimeException blocked = new IllegalStateException("진행 중인 라이브");
        doThrow(blocked).when(eventPublisher).publishEvent(new UserWithdrawnEvent(USER_ID));

        assertThatThrownBy(() -> service.withdraw(USER_ID)).isSameAs(blocked);

        verifyNoInteractions(fanProfileRepository, userBlockRepository);
        assertThat(user.isWithdrawn()).isFalse();
    }
}
