package com.umc.bscene.domain.report.controller.docs;

import com.umc.bscene.domain.report.dto.request.CommentReportRequest;
import com.umc.bscene.domain.report.dto.request.PostReportRequest;
import com.umc.bscene.domain.report.dto.response.ContentReportResponse;
import com.umc.bscene.global.response.ErrorResponse;
import com.umc.bscene.global.response.SuccessResponse;
import com.umc.bscene.global.security.entity.AuthMember;
import com.umc.bscene.global.swagger.ExploreApiResponseSchemas;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;

public interface ContentReportApi {

    @Operation(tags = "팬모드_탐색", summary = "게시물(콘텐츠) 신고",
            description = """
                    신고 사유와 '자세히 적기' 내용을 보냅니다. detail은 선택이며 최대 500자입니다.
                    소속 밴드의 게시물은 신고할 수 없고, 같은 게시물은 한 번만 신고할 수 있습니다.
                    reportType: SPAM(스팸 또는 홍보성 게시물), ABUSE(욕설 및 혐오 표현), SEXUAL(성적으로 불쾌한 내용),
                    VIOLENCE(폭력적이거나 위험한 내용), COPYRIGHT(저작권 침해), ETC(기타)
                    """,
            security = @SecurityRequirement(name = "bearerAuth"),
            requestBody = @RequestBody(required = true, content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = PostReportRequest.class), examples = {
                            @ExampleObject(name = "요청", value = """
                                    {
                                      "reportType": "COPYRIGHT",
                                      "detail": "허락 없이 다른 밴드의 공연 영상을 올렸어요."
                                    }
                                    """)
                    })), responses = {
            @ApiResponse(responseCode = "201", description = "콘텐츠 신고가 접수됐어요.", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ExploreApiResponseSchemas.ContentReportResponseEnvelope.class), examples = {
                            @ExampleObject(name = "성공", value = """
                                    {
                                      "isSuccess": true,
                                      "status": 201,
                                      "code": "REPORT201_1",
                                      "message": "콘텐츠 신고가 접수됐어요.",
                                      "result": {
                                        "targetType": "POST",
                                        "targetId": 1
                                      },
                                      "timeStamp": "2026-12-17 20:00:00"
                                    }
                                    """)
                    })),
            @ApiResponse(responseCode = "400", description = "요청값 또는 형식 오류", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {
                            @ExampleObject(name = "COMMON_400_2", ref = "#/components/examples/COMMON_400_2"),
                            @ExampleObject(name = "REPORT400_1", ref = "#/components/examples/REPORT400_1"),
                            @ExampleObject(name = "COMMON_400_3", ref = "#/components/examples/COMMON_400_3")
                    })),
            @ApiResponse(responseCode = "401", ref = "#/components/responses/AuthenticationRequired"),
            @ApiResponse(responseCode = "404", description = "대상 없음", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {
                            @ExampleObject(name = "REPORT404_1", ref = "#/components/examples/REPORT404_1")
                    })),
            @ApiResponse(responseCode = "409", description = "중복 신고", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {
                            @ExampleObject(name = "REPORT409_1", ref = "#/components/examples/REPORT409_1")
                    }))
    })
    ResponseEntity<SuccessResponse<ContentReportResponse>> reportPost(
            @Parameter(hidden = true) AuthMember authMember,
            @Parameter(description = "게시물 ID", example = "1") Long postId,
            @Valid PostReportRequest request
    );

    @Operation(tags = "팬모드_탐색", summary = "게시물 댓글 신고",
            description = """
                    신고 사유만 보냅니다. 본인이 작성한 댓글은 신고할 수 없고, 같은 댓글은 한 번만 신고할 수 있습니다.
                    댓글 신고 화면의 사유는 SPAM(스팸·광고), ABUSE(욕설·비하), SEXUAL(음란·선정적인 내용),
                    PRIVACY(개인정보 노출), ETC(기타)로 보냅니다.
                    """,
            security = @SecurityRequirement(name = "bearerAuth"),
            requestBody = @RequestBody(required = true, content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = CommentReportRequest.class), examples = {
                            @ExampleObject(name = "요청", value = """
                                    {
                                      "reportType": "PRIVACY"
                                    }
                                    """)
                    })), responses = {
            @ApiResponse(responseCode = "201", description = "댓글 신고가 접수됐어요.", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ExploreApiResponseSchemas.ContentReportResponseEnvelope.class), examples = {
                            @ExampleObject(name = "성공", value = """
                                    {
                                      "isSuccess": true,
                                      "status": 201,
                                      "code": "REPORT201_2",
                                      "message": "댓글 신고가 접수됐어요.",
                                      "result": {
                                        "targetType": "COMMENT",
                                        "targetId": 12
                                      },
                                      "timeStamp": "2026-12-17 20:00:00"
                                    }
                                    """)
                    })),
            @ApiResponse(responseCode = "400", description = "요청값 또는 형식 오류", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {
                            @ExampleObject(name = "COMMON_400_2", ref = "#/components/examples/COMMON_400_2"),
                            @ExampleObject(name = "REPORT400_2", ref = "#/components/examples/REPORT400_2"),
                            @ExampleObject(name = "COMMON_400_3", ref = "#/components/examples/COMMON_400_3")
                    })),
            @ApiResponse(responseCode = "401", ref = "#/components/responses/AuthenticationRequired"),
            @ApiResponse(responseCode = "404", description = "대상 없음", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {
                            @ExampleObject(name = "REPORT404_2", ref = "#/components/examples/REPORT404_2")
                    })),
            @ApiResponse(responseCode = "409", description = "중복 신고", content = @Content(
                    mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = {
                            @ExampleObject(name = "REPORT409_2", ref = "#/components/examples/REPORT409_2")
                    }))
    })
    ResponseEntity<SuccessResponse<ContentReportResponse>> reportComment(
            @Parameter(hidden = true) AuthMember authMember,
            @Parameter(description = "게시물 ID", example = "1") Long postId,
            @Parameter(description = "댓글 ID", example = "12") Long commentId,
            @Valid CommentReportRequest request
    );
}
