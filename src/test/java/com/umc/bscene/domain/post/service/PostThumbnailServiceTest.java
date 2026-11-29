package com.umc.bscene.domain.post.service;

import com.umc.bscene.domain.post.event.PostVideoThumbnailRequestedEvent;
import com.umc.bscene.global.media.service.MediaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostThumbnailServiceTest {

    @Mock
    private S3Client s3Client;

    @Mock
    private PostService postService;

    private PostThumbnailService service;

    private static final String BUCKET = "bscene-bucket";

    private PostThumbnailService serviceFor(String publicBase) {
        var mediaService = new MediaService(mock(S3Presigner.class), BUCKET, publicBase);
        var thumbnailService = new PostThumbnailService(s3Client, postService, mediaService);
        ReflectionTestUtils.setField(thumbnailService, "bucket", BUCKET);
        return thumbnailService;
    }

    @BeforeEach
    void setUp() {
        service = serviceFor("https://bscene-bucket.s3.ap-northeast-2.amazonaws.com");
    }

    // 우리 버킷 호스트가 아니거나, 게시물 미디어 접두사 밖이거나, 영상 확장자가 아니면 S3에 접근조차 하지 않아야 한다
    @ParameterizedTest
    @ValueSource(strings = {
            "https://attacker-bucket.s3.ap-northeast-2.amazonaws.com/post/a.mp4",
            "http://bscene-bucket.s3.ap-northeast-2.amazonaws.com/post/a.mp4",
            "https://bscene-bucket.s3.ap-northeast-2.amazonaws.com/user_profile/secret.mp4",
            "https://bscene-bucket.s3.ap-northeast-2.amazonaws.com/recordings/live-1/segment.mp4",
            "https://bscene-bucket.s3.ap-northeast-2.amazonaws.com/post/../user_profile/x.mp4",
            "https://bscene-bucket.s3.ap-northeast-2.amazonaws.com/post/a.jpg",
            "https://bscene-bucket.s3.ap-northeast-2.amazonaws.com/post/a.mp4?x=1",
            "https://bscene-bucket.s3.ap-northeast-2.amazonaws.com/",
            "not a url at all",
            "/post/a.mp4"
    })
    void 허용되지_않은_영상_URL은_S3에_접근하지_않는다(String videoUrl) {
        service.handle(new PostVideoThumbnailRequestedEvent(1L, videoUrl));

        verifyNoInteractions(s3Client);
        verify(postService, never()).applyGeneratedThumbnail(any(), any());
    }

    @Test
    void OCI에서도_게시글_MOV의_실제_버킷과_키로_크기를_확인한다() {
        String base = "https://storage.example/n/test/b/bscene-bucket/o";
        String key = "post/9a437c83-c1e7-4d35-8ef0-fbca9cdf3764.MOV";
        var ociService = serviceFor(base);
        var request = HeadObjectRequest.builder().bucket(BUCKET).key(key).build();
        when(s3Client.headObject(request)).thenReturn(HeadObjectResponse.builder().contentLength(0L).build());

        ociService.handle(new PostVideoThumbnailRequestedEvent(1L, base + "/" + key));

        verify(s3Client).headObject(request);
        verifyNoInteractions(postService);
    }

    @Test
    void 허용_범위를_넘는_크기의_영상은_내려받지_않는다() {
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(600L * 1024 * 1024).build());

        service.handle(new PostVideoThumbnailRequestedEvent(
                1L, "https://bscene-bucket.s3.ap-northeast-2.amazonaws.com/post/a.mp4"));

        verify(s3Client).headObject(any(HeadObjectRequest.class));
        verify(s3Client, never()).getObject(any(software.amazon.awssdk.services.s3.model.GetObjectRequest.class),
                any(java.nio.file.Path.class));
        verify(postService, never()).applyGeneratedThumbnail(any(), any());
    }
}
