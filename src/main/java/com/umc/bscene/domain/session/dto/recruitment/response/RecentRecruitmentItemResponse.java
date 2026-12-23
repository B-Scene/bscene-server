package com.umc.bscene.domain.session.dto.recruitment.response;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.umc.bscene.domain.session.entity.SessionRecruitment;
import com.umc.bscene.domain.session.entity.SessionRecruitmentView;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.session.enums.SkillLevel;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@JsonPropertyOrder({
        "viewId", "sessionRecruitmentId", "dDay", "isClosed", "isInterested",
        "recruitmentTitle", "bandName", "bandGenres", "bandRegions",
        "postedAgo", "summary", "part", "skillLevel"
})
public record RecentRecruitmentItemResponse(
        Long viewId,
        Long sessionRecruitmentId,
        long dDay,
        boolean isClosed,
        boolean isInterested,
        String recruitmentTitle,
        String bandName,
        List<String> bandGenres,      // 밴드 장르 한글명 목록
        List<String> bandRegions,     // 밴드 지역 한글명 목록
        long postedAgo,
        String summary,
        Part part,
        SkillLevel skillLevel
) {
    public static RecentRecruitmentItemResponse from(
            SessionRecruitmentView view,
            boolean isInterested
    ) {
        SessionRecruitment recruitment = view.getSessionRecruitment();
        return new RecentRecruitmentItemResponse(
                view.getSessionRecruitmentViewId(),
                recruitment.getSessionRecruitmentId(),
                ChronoUnit.DAYS.between(
                        LocalDateTime.now().toLocalDate(),
                        recruitment.getDeadlineAt().toLocalDate()
                ),
                !recruitment.getDeadlineAt().isAfter(LocalDateTime.now()),
                isInterested,
                recruitment.getRecruitmentTitle(),
                recruitment.getBand().getName(),
                recruitment.getBand().getGenreNames(),
                recruitment.getBand().getRegionNames(),
                Math.max(0, ChronoUnit.DAYS.between(
                        recruitment.getCreatedAt().toLocalDate(),
                        LocalDateTime.now().toLocalDate()
                )),
                recruitment.getSummary(),
                recruitment.getPart(),
                recruitment.getSkillLevel()
        );
    }
}
