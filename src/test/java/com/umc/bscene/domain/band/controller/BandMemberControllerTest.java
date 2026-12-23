package com.umc.bscene.domain.band.controller;

import com.umc.bscene.domain.band.service.BandService;
import com.umc.bscene.global.security.entity.AuthMember;
import com.umc.bscene.support.StreamFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BandMemberControllerTest {
    @Test
    void usesAuthenticatedRequesterForBothMemberManagementQueries() {
        BandService service = mock(BandService.class);
        var controller = new BandMemberController(service);
        var requester = new AuthMember(StreamFixtures.bandUser(7L));
        when(service.getMembers(7L, 10L)).thenReturn(List.of());
        when(service.searchInviteTargets(7L, 10L, "name")).thenReturn(List.of());

        controller.getMembers(requester, 10L);
        controller.searchInviteTargets(requester, 10L, "name");

        verify(service).getMembers(7L, 10L);
        verify(service).searchInviteTargets(7L, 10L, "name");
    }
}
