package com.umc.bscene.domain.report.controller;

import com.umc.bscene.domain.report.controller.docs.ContentReportApi;
import com.umc.bscene.domain.report.dto.request.CommentReportRequest;
import com.umc.bscene.domain.report.dto.request.PostReportRequest;
import com.umc.bscene.domain.report.dto.response.ContentReportResponse;
import com.umc.bscene.domain.report.response.code.ReportSuccessCode;
import com.umc.bscene.domain.report.service.ContentReportService;
import com.umc.bscene.global.response.SuccessResponse;
import com.umc.bscene.global.security.entity.AuthMember;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class ContentReportController implements ContentReportApi {

    private final ContentReportService contentReportService;

    // 게시물(콘텐츠) 신고 API (소속 밴드의 게시물은 신고 불가)
    @PostMapping("/posts/{postId}/reports")
    public ResponseEntity<SuccessResponse<ContentReportResponse>> reportPost(
            @AuthenticationPrincipal AuthMember authMember,
            @PathVariable Long postId,
            @Valid @RequestBody PostReportRequest request
    ) {
        ContentReportResponse response = contentReportService.reportPost(authMember.getUser().getId(), postId, request);
        SuccessResponse<ContentReportResponse> successResponse = SuccessResponse.of(
                response,
                ReportSuccessCode.POST_REPORT_SUCCESS
        );

        return ResponseEntity.status(successResponse.getStatus()).body(successResponse);
    }

    // 게시물 댓글 신고 API (본인 댓글은 신고 불가)
    @PostMapping("/posts/{postId}/comments/{commentId}/reports")
    public ResponseEntity<SuccessResponse<ContentReportResponse>> reportComment(
            @AuthenticationPrincipal AuthMember authMember,
            @PathVariable Long postId,
            @PathVariable Long commentId,
            @Valid @RequestBody CommentReportRequest request
    ) {
        ContentReportResponse response = contentReportService.reportComment(
                authMember.getUser().getId(), postId, commentId, request);
        SuccessResponse<ContentReportResponse> successResponse = SuccessResponse.of(
                response,
                ReportSuccessCode.COMMENT_REPORT_SUCCESS
        );

        return ResponseEntity.status(successResponse.getStatus()).body(successResponse);
    }
}
