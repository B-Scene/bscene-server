package com.umc.bscene.domain.stream.dto.response;

import com.umc.bscene.domain.stream.enums.ReplayStatus;

public record StreamSummaryResponse(
        String title,
        int durationSec,
        int closedViewerCount,
        ReplayStatus replayStatus   // NONE | UPLOADING | READY | EXPIRED. 조회수를 올리지 않고 다시보기 생성 상태를 확인하는 용도
) {}
