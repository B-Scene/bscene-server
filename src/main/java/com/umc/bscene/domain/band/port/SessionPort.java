package com.umc.bscene.domain.band.port;

public interface SessionPort {

    long getActiveSessionApplicantCount(Long bandId);

    // 오너가 탈퇴했는데 넘겨받을 정식 멤버가 없어 운영이 멈춘 밴드의 진행 중 모집 공고를 내린다 (soft delete)
    void closeRecruitmentsOfBand(Long bandId);
}
