package com.umc.bscene.global.media.service;

import com.umc.bscene.global.exception.BaseException;
import com.umc.bscene.global.media.MediaFileType;
import com.umc.bscene.global.media.dto.request.MediaPresignedUrlRequest;
import com.umc.bscene.global.media.dto.response.MediaPresignedUrlResponse;
import com.umc.bscene.global.media.enums.MediaCategory;
import com.umc.bscene.global.response.code.GeneralErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriUtils;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

@Service
public class MediaService {

    // 업로드 창구가 오래 열려있지 않도록 짧게 제한
    private static final Duration PRESIGNED_URL_EXPIRATION = Duration.ofMinutes(5);

    private final S3Presigner s3Presigner;
    private final String bucket;
    private final URI publicBase;

    public MediaService(S3Presigner s3Presigner, @Value("${object-storage.bucket}") String bucket,
                        @Value("${object-storage.media-base-url}") String mediaBaseUrl) {
        this.s3Presigner = s3Presigner;
        this.bucket = bucket;
        this.publicBase = URI.create(mediaBaseUrl.endsWith("/") ? mediaBaseUrl : mediaBaseUrl + "/");
    }

    public MediaPresignedUrlResponse createPresignedUrl(MediaPresignedUrlRequest request) {
        if ((request.category() == MediaCategory.SESSION_PROFILE
                || request.category() == MediaCategory.SESSION_PORTFOLIO)
                && (MediaFileType.isGifPath(request.fileName().strip())
                || "image/gif".equalsIgnoreCase(request.contentType().split(";", 2)[0].strip()))) {
            throw new BaseException(GeneralErrorCode.INVALID_HTTP_MESSAGE_PARAMETER);
        }
        String key = generateKey(request.category(), request.fileName());

        PutObjectRequest objectRequest = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(request.contentType())
                .build();

        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(PRESIGNED_URL_EXPIRATION)
                .putObjectRequest(objectRequest)
                .build();

        PresignedPutObjectRequest presignedRequest = s3Presigner.presignPutObject(presignRequest);
        return new MediaPresignedUrlResponse(presignedRequest.url().toString(), fileUrl(key));
    }

    private String generateKey(MediaCategory category, String fileName) {
        String extension = fileName.contains(".")
                ? fileName.substring(fileName.lastIndexOf('.'))
                : "";

        return category.name().toLowerCase() + "/" + UUID.randomUUID() + extension;
    }

    public String fileUrl(String key) {
        return publicBase + UriUtils.encodePath(key, StandardCharsets.UTF_8);
    }

    // 썸네일 입력은 외부에서 오므로 설정된 호스트, 포트와 버킷 경로를 모두 확인한다.
    public String objectKey(String url) {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !publicBase.getHost().equalsIgnoreCase(uri.getHost())
                || httpsPort(uri) != httpsPort(publicBase) || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !uri.getRawPath().startsWith(publicBase.getRawPath())) {
            throw new IllegalArgumentException("설정된 공개 버킷의 미디어 주소가 필요합니다.");
        }
        String key = uri.getPath().substring(publicBase.getPath().length());
        if (key.isBlank() || key.contains("\\") || uri.getRawPath().toLowerCase(Locale.ROOT).contains("%2f")
                || Arrays.stream(key.split("/", -1)).anyMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."))) {
            throw new IllegalArgumentException("미디어 파일 경로가 올바르지 않습니다.");
        }
        return key;
    }

    private static int httpsPort(URI uri) {
        return uri.getPort() == -1 ? 443 : uri.getPort();
    }
}
