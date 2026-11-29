package com.umc.bscene.global.media.service;

import com.umc.bscene.global.exception.BaseException;
import com.umc.bscene.global.media.dto.request.MediaPresignedUrlRequest;
import com.umc.bscene.global.media.enums.MediaCategory;
import com.umc.bscene.global.response.code.GeneralErrorCode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class MediaServiceTest {
    private static final String DEV_MEDIA = "https://objectstorage.ap-osaka-1.oraclecloud.com/n/namespace/b/dev-media/o";
    private static final URI OCI_ENDPOINT = URI.create("https://namespace.compat.objectstorage.ap-osaka-1.oci.customer-oci.com");
    private static final StaticCredentialsProvider CREDENTIALS = StaticCredentialsProvider.create(
            AwsBasicCredentials.create("test-access", "test-secret"));

    @Test
    void awsKeepsExistingFileUrlForTheSameObjectAsTheUploadUrl() {
        String base = "https://aws-media.s3.ap-northeast-2.amazonaws.com";
        try (var signer = S3Presigner.builder().region(Region.AP_NORTHEAST_2).credentialsProvider(CREDENTIALS).build()) {
            var service = new MediaService(signer, "aws-media", base);
            var response = service.createPresignedUrl(new MediaPresignedUrlRequest(
                    MediaCategory.USER_PROFILE, "photo.jpg", "image/jpeg"));

            URI upload = URI.create(response.presignedUrl());
            assertThat(upload.getPath()).startsWith("/user_profile/").endsWith(".jpg");
            assertThat(response.fileUrl()).isEqualTo(base + upload.getPath());
            assertThat(service.objectKey("https://AWS-MEDIA.s3.ap-northeast-2.amazonaws.com:443" + upload.getPath()))
                    .isEqualTo(upload.getPath().substring(1));
        }
    }

    @Test
    void ociSignsTheSelectedMovWithItsContentTypeAndReturnsAPersistentReadUrl() {
        try (var realSigner = S3Presigner.builder().region(Region.of("ap-osaka-1")).credentialsProvider(CREDENTIALS)
                .endpointOverride(OCI_ENDPOINT)
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build()).build()) {
            var signer = spy(realSigner);
            var service = new MediaService(signer, "dev-media", DEV_MEDIA);
            var response = service.createPresignedUrl(
                    new MediaPresignedUrlRequest(MediaCategory.POST, "concert.mov", "video/quicktime"));
            var request = ArgumentCaptor.forClass(PutObjectPresignRequest.class);
            verify(signer).presignPutObject(request.capture());

            URI upload = URI.create(response.presignedUrl());
            String key = service.objectKey(response.fileUrl());
            assertThat(key).startsWith("post/").endsWith(".mov");
            assertThat(upload.getHost()).isEqualTo(OCI_ENDPOINT.getHost());
            assertThat(upload.getPath()).isEqualTo("/dev-media/" + key);
            assertThat(request.getValue().putObjectRequest().contentType()).isEqualTo("video/quicktime");
            assertThat(response.fileUrl()).isEqualTo(DEV_MEDIA + "/" + key);
        }
    }

    @Test
    void onlyObjectsUnderTheConfiguredPublicBucketCanBeReadAsThumbnailInputs() {
        var service = new MediaService(mock(S3Presigner.class), "dev-media", DEV_MEDIA + "/");
        String key = "session_portfolio/thumbnails/공연 사진#1.jpg";
        assertThat(service.objectKey(service.fileUrl(key))).isEqualTo(key);
        assertThatIllegalArgumentException().isThrownBy(() ->
                service.objectKey(DEV_MEDIA.replace("/dev-media/", "/dev-recordings/") + "/post/video.mov"));
    }

    @Test
    void portfolioRejectsGifContentTypeDespiteDifferentFileExtension() {
        var service = new MediaService(mock(S3Presigner.class), "dev-media", DEV_MEDIA);
        assertThatExceptionOfType(BaseException.class)
                .isThrownBy(() -> service.createPresignedUrl(new MediaPresignedUrlRequest(
                        MediaCategory.SESSION_PORTFOLIO, "cover.png", "image/GIF; charset=binary")))
                .extracting(BaseException::getBaseResponseCode)
                .isEqualTo(GeneralErrorCode.INVALID_HTTP_MESSAGE_PARAMETER);
    }
}
