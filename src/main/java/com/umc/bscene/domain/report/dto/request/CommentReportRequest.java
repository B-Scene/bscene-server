package com.umc.bscene.domain.report.dto.request;

import com.umc.bscene.domain.stream.enums.ReportType;
import jakarta.validation.constraints.NotNull;

// 댓글 신고 요청 (댓글 신고 바텀시트에는 상세 입력란이 없다)
public record CommentReportRequest(

        // enum 허용 값 검증은 Jackson 역직렬화 단계에서 이뤄진다
        @NotNull(message = "reportType 필드는 필수 값입니다.")
        ReportType reportType
) {
}
