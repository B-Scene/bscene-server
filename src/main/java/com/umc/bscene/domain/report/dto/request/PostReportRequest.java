package com.umc.bscene.domain.report.dto.request;

import com.umc.bscene.domain.stream.enums.ReportType;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.Length;

// 게시물(콘텐츠) 신고 요청
public record PostReportRequest(

        // enum 허용 값 검증은 Jackson 역직렬화 단계에서 이뤄진다
        @NotNull(message = "reportType 필드는 필수 값입니다.")
        ReportType reportType,

        // '자세히 적기 (선택)' 입력 내용
        @Length(max = 500, message = "detail 필드는 최대 500자까지 작성할 수 있습니다.")
        String detail
) {
}
