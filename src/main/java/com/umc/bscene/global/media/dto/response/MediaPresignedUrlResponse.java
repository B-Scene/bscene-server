package com.umc.bscene.global.media.dto.response;

public record MediaPresignedUrlResponse(
        // 클라이언트가 이 URL로 파일을 직접 PUT 업로드
        String presignedUrl,
        // 프로필·게시글 등에 저장하고 나중에 열 수 있는 파일 주소
        String fileUrl
) {
}
