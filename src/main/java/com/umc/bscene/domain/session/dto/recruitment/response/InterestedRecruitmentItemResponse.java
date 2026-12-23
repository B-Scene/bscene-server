package com.umc.bscene.domain.session.dto.recruitment.response;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.umc.bscene.domain.session.entity.SessionRecruitment;
import com.umc.bscene.domain.session.entity.SessionRecruitmentInterest;
import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.session.enums.SkillLevel;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@JsonPropertyOrder({
        "interestId", "sessionRecruitmentId", "dDay", "isClosed", "isInterested",
        "recruitmentTitle", "bandName", "bandGenres", "bandRegions",
        "postedAgo", "summary", "part", "skillLevel"
})
public record InterestedRecruitmentItemResponse(
        Long interestId,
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
    public static InterestedRecruitmentItemResponse from(
            SessionRecruitmentInterest interest
    ) {
        SessionRecruitment recruitment = interest.getSessionRecruitment();
        return new InterestedRecruitmentItemResponse(
                interest.getSessionRecruitmentInterestId(),
                recruitment.getSessionRecruitmentId(),
                ChronoUnit.DAYS.between(
                        LocalDateTime.now().toLocalDate(),
                        recruitment.getDeadlineAt().toLocalDate()
                ),
                !recruitment.getDeadlineAt().isAfter(LocalDateTime.now()),
                true,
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
