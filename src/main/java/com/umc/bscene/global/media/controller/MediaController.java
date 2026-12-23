package com.umc.bscene.global.media.controller;

import com.umc.bscene.global.media.service.MediaCleanupService;
import com.umc.bscene.global.media.controller.docs.MediaApi;
import com.umc.bscene.global.media.dto.request.MediaPresignedUrlRequest;
import com.umc.bscene.global.media.dto.response.MediaPresignedUrlResponse;
import com.umc.bscene.global.media.response.code.MediaSuccessCode;
import com.umc.bscene.global.media.service.MediaService;
import com.umc.bscene.global.response.SuccessResponse;
import com.umc.bscene.global.security.entity.AuthMember;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class MediaController implements MediaApi {

    private final MediaService mediaService;
    private final MediaCleanupService mediaCleanupService;

    // 파일 업로드용 프리사인드 URL 발급 (클라이언트가 이 URL로 S3에 직접 PUT 후, fileUrl을 콘텐츠 등록/수정 API에 전달)
    @PostMapping("/media/presigned-url")
    public ResponseEntity<SuccessResponse<MediaPresignedUrlResponse>> createPresignedUrl(
            @AuthenticationPrincipal AuthMember authMember,
            @Valid @RequestBody MediaPresignedUrlRequest request
    ) {
        MediaPresignedUrlResponse response = mediaService.createPresignedUrl(request);
        // 24시간 안에 어디에도 연결되지 않으면 정리 작업이 지운다
        mediaCleanupService.trackUpload(response.fileUrl());
        SuccessResponse<MediaPresignedUrlResponse> successResponse = SuccessResponse.of(
                response,
                MediaSuccessCode.PRESIGNED_URL_CREATE_SUCCESS
        );

        return ResponseEntity.status(successResponse.getStatus()).body(successResponse);
    }
}
