package com.umc.bscene.domain.search.event;

import com.umc.bscene.domain.search.repository.FanModeRecentSearchRepository;
import com.umc.bscene.domain.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

// 회원 탈퇴 시 팬 모드 최근 검색어 삭제
@Component
@RequiredArgsConstructor
public class SearchUserWithdrawalListener {

    private final FanModeRecentSearchRepository fanModeRecentSearchRepository;

    @EventListener
    public void handle(UserWithdrawnEvent event) {
        fanModeRecentSearchRepository.deleteAllByUser_Id(event.userId());
    }
}
