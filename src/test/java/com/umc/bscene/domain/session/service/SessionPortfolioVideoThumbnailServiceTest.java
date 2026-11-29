package com.umc.bscene.domain.session.service;

import com.umc.bscene.domain.session.repository.SessionApplicationLinkRepository;
import com.umc.bscene.global.media.service.MediaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class SessionPortfolioVideoThumbnailServiceTest {

    private static final String BUCKET = "test-bucket";
    private static final String PUBLIC_BASE = "https://storage.example/n/test/b/test-bucket/o";
    private final S3Client s3Client = mock(S3Client.class);
    private final SessionPortfolioVideoThumbnailService service = new SessionPortfolioVideoThumbnailService(
            s3Client, mock(SessionApplicationLinkRepository.class), mock(TransactionTemplate.class),
            new MediaService(mock(S3Presigner.class), BUCKET, PUBLIC_BASE));

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "bucket", BUCKET);
    }

    @Test
    void OCI_포트폴리오_영상은_해당_버킷에서_크기를_확인한다() {
        String key = "session_portfolio/9a437c83-c1e7-4d35-8ef0-fbca9cdf3764.mov";
        var request = HeadObjectRequest.builder().bucket(BUCKET).key(key).build();
        when(s3Client.headObject(request)).thenReturn(HeadObjectResponse.builder().contentLength(0L).build());

        service.generateAsync(1L, PUBLIC_BASE + "/" + key);

        verify(s3Client).headObject(request);
        verifyNoMoreInteractions(s3Client);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "post/9a437c83-c1e7-4d35-8ef0-fbca9cdf3764.mp4",
            "session_portfolio/9a437c83-c1e7-4d35-8ef0-fbca9cdf3764.jpg"
    })
    void 다른_카테고리나_이미지는_썸네일_추출에서_제외한다(String key) {
        service.generateAsync(1L, PUBLIC_BASE + "/" + key);

        verifyNoInteractions(s3Client);
    }
}
