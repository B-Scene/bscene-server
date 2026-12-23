package com.umc.bscene.domain.session.dto.recruitment.response;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Builder;
import lombok.Getter;
import java.util.List;

@Getter
@Builder
@JsonPropertyOrder({
        "sessionRecruitmentId", "dDay", "recruitmentTitle",
        "bandName", "bandGenres", "bandRegions", "postedAgo", "summary"
})
public class ManagedRecruitmentItemResponse {
    private Long sessionRecruitmentId;
    private Long dDay;
    private String recruitmentTitle;
    private String bandName;
    private List<String> bandGenres;
    private List<String> bandRegions;
    private Long postedAgo;
    private String summary;
}
