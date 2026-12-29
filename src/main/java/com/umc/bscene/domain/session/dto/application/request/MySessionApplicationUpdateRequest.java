package com.umc.bscene.domain.session.dto.application.request;

import com.umc.bscene.domain.session.enums.Part;
import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.session.converter.SessionGenreFormat;
import com.umc.bscene.domain.session.converter.SessionRegionFormat;
import com.umc.bscene.domain.session.enums.SkillLevel;
import com.umc.bscene.domain.session.enums.AvailableActivity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.validator.constraints.URL;

import java.util.List;

@Getter
@NoArgsConstructor
public class MySessionApplicationUpdateRequest {

    @NotBlank(message = "지원서 제목은 필수입니다.")
    @Size(max = 50, message = "지원서 제목은 50자 이하여야 합니다.")
    private String title;

    @NotBlank(message = "지원서 용도는 필수입니다.")
    @Size(max = 50, message = "지원서 용도는 50자 이하여야 합니다.")
    private String purpose;

    @NotBlank(message = "세션 한줄소개는 필수입니다.")
    @Size(max = 50, message = "세션 한줄소개는 50자 이하여야 합니다.")
    private String oneLineIntro;

    @NotNull(message = "세션 파트는 필수입니다.")
    private Part part;

    @NotNull(message = "실력대는 필수입니다.")
    private SkillLevel skillLevel;

    @NotNull(message = "장르는 필수입니다.")
    @SessionGenreFormat
    private Genre genre;

    @NotNull(message = "활동 지역은 필수입니다.")
    @SessionRegionFormat
    @io.swagger.v3.oas.annotations.media.Schema(implementation = String.class,
            description = "활동 지역. 지역 미상(UNKNOWN)은 선택할 수 없습니다.",
            allowableValues = {"SEOUL", "GYEONGGI", "INCHEON", "BUSAN", "DAEGU", "GWANGJU", "DAEJEON",
                    "ULSAN", "SEJONG", "CHUNGBUK", "CHUNGNAM", "JEONBUK", "JEONNAM", "GYEONGBUK",
                    "GYEONGNAM", "GANGWON", "JEJU"})
    private Region region;

    @NotBlank(message = "세션 소개글은 필수입니다.")
    @Size(max = 500, message = "세션 소개글은 500자 이하여야 합니다.")
    private String intro;

    @NotEmpty(message = "가능한 활동을 하나 이상 선택해주세요.")
    private List<@NotNull AvailableActivity> availableActivities;

    @Valid
    @Size(max = 3, message = "경력은 최대 3개까지 등록할 수 있습니다.")
    private List<CareerRequest> careers;

    @Valid
    @Size(max = 3, message = "포트폴리오 링크는 최대 3개까지 등록할 수 있습니다.")
    private List<PortfolioLinkRequest> portfolioLinks;

    @Getter
    @NoArgsConstructor
    public static class PortfolioLinkRequest {

        @NotBlank(message = "포트폴리오 URL은 비어 있을 수 없습니다.")
        @URL(message = "올바른 URL 형식이어야 합니다.")
        private String url;
    }

    @Getter
    @NoArgsConstructor
    public static class CareerRequest {
        @NotBlank(message = "경력명은 필수입니다.")
        @Size(max = 50, message = "경력명은 50자 이하여야 합니다.")
        private String name;

        @NotBlank(message = "경력 기간은 필수입니다.")
        @Size(max = 50, message = "경력 기간은 50자 이하여야 합니다.")
        private String period;

        @Size(max = 50, message = "경력 상세내용은 50자 이하여야 합니다.")
        private String description;
    }
}
