package com.umc.bscene.domain.band.controller.docs;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.dto.response.BandDetailResponse;
import com.umc.bscene.domain.band.dto.response.BandRecommendResponse;
import com.umc.bscene.global.response.ErrorResponse;
import com.umc.bscene.global.response.SuccessResponse;
import com.umc.bscene.global.security.entity.AuthMember;
import com.umc.bscene.global.swagger.ExploreApiResponseSchemas;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.http.ResponseEntity;

import java.util.List;

public interface ExploreBandApi {

    @Operation(tags = "팬모드_탐색", summary = "추천 밴드 조회",
            description = "개인화 추천 밴드 목록을 조회합니다. 다음 페이지는 응답의 nextCursor를 사용합니다. "
                    + "recommendationRequestId는 페이지마다 새로 발급되며, 이 목록에서 밴드를 누르면 "
                    + "밴드 프로필·상세 조회에 그대로 전달해 주세요. fallback은 취향 기반 후보가 없어 "
                    + "인기·신생 밴드로 채운 경우 true입니다. "
                    + "장르·지역 필터는 각각 여러 개 선택할 수 있으며, 같은 항목끼리는 OR, 장르와 지역 사이는 AND로 적용됩니다. "
                    + "필터를 쓰면 선호 여부와 관계없이 조건에 맞는 밴드를 추천순으로 반환하고, 없으면 빈 목록을 반환합니다. "
                    + "필터를 바꾸면 cursor 없이 첫 페이지부터 다시 조회하고, 다음 페이지에는 같은 필터를 함께 전달해 주세요.",
            security = @SecurityRequirement(name = "bearerAuth"), responses = {
            @ApiResponse(responseCode = "200", description = "추천 밴드 목록을 조회했습니다.", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ExploreApiResponseSchemas.BandRecommendResponseEnvelope.class), examples = {
                            @ExampleObject(name = "성공", value = """
                                    {
                                      "isSuccess": true,
                                      "status": 200,
                                      "code": "BAND200_10",
                                      "message": "추천 밴드 목록을 조회했습니다.",
                                      "result": {
                                        "bands": [
                                          {
                                            "bandId": 300,
                                            "name": "세렝게티",
                                            "genres": ["INDIE"],
                                            "regions": ["SEOUL"],
                                            "profileImageUrl": null,
                                            "description": "세렝게티는 아프로 소울 펑크를 구사하는 남성 3인조 록 밴드이다.",
                                            "score": 7.118250000000001,
                                            "reason": "선호 장르 일치"
                                          },
                                          {
                                            "bandId": 211,
                                            "name": "얄개들",
                                            "genres": ["INDIE"],
                                            "regions": ["SEOUL"],
                                            "profileImageUrl": null,
                                            "description": "얄개들은 직설적인 가사와 펑크 에너지를 내세우는 인디 록 밴드이다.",
                                            "score": 6.97325,
                                            "reason": "선호 장르 일치"
                                          }
                                        ],
                                        "hasNext": true,
                                        "nextCursor": 2,
                                        "fallback": false,
                                        "recommendationRequestId": "3f2b8c1e-6d4a-4f7b-9a21-0c5e7d8b9f10"
                                      },
                                      "timeStamp": "2026-07-20 04:38:16"
                                    }
                                    """)
                    })),
            @ApiResponse(responseCode = "400", description = "요청값 또는 형식 오류", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {
                            @ExampleObject(name = "COMMON_400_3", ref = "#/components/examples/COMMON_400_3")
                    })),
            @ApiResponse(responseCode = "401", ref = "#/components/responses/AuthenticationRequired")
    })
    ResponseEntity<SuccessResponse<BandRecommendResponse>> getRecommendedBands(
            @Parameter(hidden = true) AuthMember authMember,
            @Parameter(description = "이전 응답의 nextCursor. 첫 페이지는 생략합니다.") Long cursor,
            @Parameter(description = "페이지 크기. 기본값 및 상한은 10입니다.") Integer size,
            @Parameter(description = "더미 밴드와 관련 콘텐츠 포함 여부. 기본값은 true입니다.") boolean withDummy,
            @Parameter(description = "장르 코드 목록 (복수 선택). 예: genre=INDIE,JAZZ 또는 genre=INDIE&genre=JAZZ. 생략하면 전체입니다.")
            List<Genre> genres,
            @Parameter(description = "지역 코드 목록 (복수 선택). 예: region=SEOUL,BUSAN 또는 region=SEOUL&region=BUSAN. 생략하면 전체입니다.")
            List<Region> regions
    );

    @Operation(tags = "팬모드_탐색", summary = "밴드 프로필 조회",
            description = "밴드 기본 정보, 팔로우 상태, 라이브 진행 여부를 조회합니다.",
            security = @SecurityRequirement(name = "bearerAuth"), responses = {
            @ApiResponse(responseCode = "200", description = "밴드 상세 정보를 조회했습니다.", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ExploreApiResponseSchemas.BandDetailResponseEnvelope.class), examples = {
                            @ExampleObject(name = "라이브 없음", value = """
                                    {
                                      "isSuccess": true,
                                      "status": 200,
                                      "code": "BAND200_12",
                                      "message": "밴드 상세 정보를 조회했습니다.",
                                      "result": {
                                        "bandId": 1,
                                        "name": "WAVY",
                                        "genres": ["INDIE"],
                                        "regions": ["SEOUL"],
                                        "profileImageUrl": "https://cdn.bscene.com/band-profile.jpg",
                                        "description": "몽환적인 사운드와 감각적인 스타일로 주목받는 3인조 밴드",
                                        "followerCount": 560,
                                        "isFollowing": false,
                                        "isLive": false,
                                        "liveId": null
                                      },
                                      "timeStamp": "2026-07-21 23:40:11"
                                    }
                                    """),
                            @ExampleObject(name = "라이브 중", value = """
                                    {
                                      "isSuccess": true,
                                      "status": 200,
                                      "code": "BAND200_12",
                                      "message": "밴드 상세 정보를 조회했습니다.",
                                      "result": {
                                        "bandId": 1,
                                        "name": "WAVY",
                                        "genres": ["INDIE"],
                                        "regions": ["SEOUL"],
                                        "profileImageUrl": "https://cdn.bscene.com/band-profile.jpg",
                                        "description": "몽환적인 사운드와 감각적인 스타일로 주목받는 3인조 밴드",
                                        "followerCount": 560,
                                        "isFollowing": true,
                                        "isLive": true,
                                        "liveId": 12
                                      },
                                      "timeStamp": "2026-07-21 23:40:11"
                                    }
                                    """)
                    })),
            @ApiResponse(responseCode = "400", description = "요청값 또는 형식 오류", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {
                            @ExampleObject(name = "COMMON_400_3", ref = "#/components/examples/COMMON_400_3")
                    })),
            @ApiResponse(responseCode = "401", ref = "#/components/responses/AuthenticationRequired"),
            @ApiResponse(responseCode = "404", description = "대상 없음", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {
                            @ExampleObject(name = "BAND404_1", ref = "#/components/examples/BAND404_1")
                    }))
    })
    ResponseEntity<SuccessResponse<BandDetailResponse>> getBandDetail(
            @Parameter(hidden = true) AuthMember authMember,
            @Parameter(description = "밴드 ID", example = "1") Long bandId,
            @Parameter(description = "추천 목록에서 눌러 들어온 경우, 추천 응답의 recommendationRequestId. 그 외 진입은 생략합니다.",
                    example = "3f2b8c1e-6d4a-4f7b-9a21-0c5e7d8b9f10") String recommendationRequestId
    );
}
