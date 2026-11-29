package com.umc.bscene.global.media.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;
import java.util.List;
import java.util.regex.Pattern;

@Configuration
public class S3Config {
    private final URI endpoint;
    private final Region region;
    private final StaticCredentialsProvider credentials;

    public S3Config(Environment env) {
        String address = env.getProperty("object-storage.endpoint");
        String bucket = required(env, "object-storage.bucket");
        String recordingBucket = required(env, "object-storage.recording-bucket");
        URI mediaBase = httpsUrl(required(env, "object-storage.media-base-url"));
        if (StringUtils.hasText(address)) {
            // OCI 설정 누락 시 운영 AWS 자격 증명으로 요청하지 않도록 실제 dev 입력값을 확인한다.
            for (String name : List.of("REGION", "BUCKET", "ACCESS_KEY_ID", "SECRET_KEY")) {
                required(env, "OBJECT_STORAGE_" + name);
            }
            endpoint = httpsUrl(address);
            if (!(endpoint.getRawPath().isEmpty() || endpoint.getRawPath().equals("/"))) {
                throw new IllegalArgumentException("object-storage.endpoint에는 버킷 경로를 포함할 수 없습니다.");
            }
            if (bucket.equals(recordingBucket)) {
                throw new IllegalStateException("object-storage.recording-bucket에는 별도의 비공개 버킷이 필요합니다.");
            }
            if (!mediaBase.getRawPath().matches("/n/[^/]+/b/" + Pattern.quote(bucket) + "/o/?")) {
                throw new IllegalArgumentException("object-storage.media-base-url에는 공개 미디어 버킷의 /n/{namespace}/b/{bucket}/o 주소가 필요합니다.");
            }
        } else {
            endpoint = null;
            if (!bucket.equals(recordingBucket)) {
                throw new IllegalStateException("AWS에서는 미디어와 녹화에 같은 버킷을 사용합니다.");
            }
        }
        region = Region.of(required(env, "object-storage.region"));
        credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create(
                required(env, "object-storage.access-key-id"), required(env, "object-storage.secret-key")));
    }

    private static String required(Environment env, String name) {
        String value = env.getProperty(name);
        if (!StringUtils.hasText(value)) throw new IllegalStateException("스토리지 설정이 필요합니다: " + name);
        return value;
    }

    private static URI httpsUrl(String value) {
        URI uri = URI.create(value.strip());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("스토리지에는 HTTPS 기본 주소가 필요합니다.");
        }
        return uri;
    }

    @Bean
    public S3Presigner s3Presigner() {
        var builder = S3Presigner.builder().region(region).credentialsProvider(credentials);
        if (endpoint != null) {
            // 플레이어는 재생 URL만 받으므로 GET 서명에 SDK 전용 체크섬 요청 헤더를 추가하지 않는다.
            builder.endpointOverride(endpoint).serviceConfiguration(S3Configuration.builder()
                    .pathStyleAccessEnabled(true).checksumValidationEnabled(false).build());
        }
        return builder.build();
    }

    // 서버 측에서 직접 업로드/다운로드가 필요한 경우(예: 영상 첫 프레임 썸네일 생성)에 사용
    @Bean
    public S3Client s3Client() {
        var builder = S3Client.builder().region(region).credentialsProvider(credentials);
        if (endpoint != null) {
            builder.endpointOverride(endpoint).forcePathStyle(true);
        }
        return builder.build();
    }
}
