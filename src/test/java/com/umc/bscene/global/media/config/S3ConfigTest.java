package com.umc.bscene.global.media.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class S3ConfigTest {
    private static final String OCI_HOST = "namespace.compat.objectstorage.ap-osaka-1.oci.customer-oci.com";

    @Test
    void legacyAwsEnvironmentKeepsDefaultEndpointAndRegion() throws IOException {
        var env = legacyEnvironment();
        String recordingBucket = env.getRequiredProperty("object-storage.recording-bucket");
        assertThat(recordingBucket).isEqualTo("aws-bucket");
        assertThat(env.getProperty("object-storage.media-base-url"))
                .isEqualTo("https://aws-bucket.s3.ap-northeast-2.amazonaws.com");
        try (var signer = new S3Config(env).s3Presigner()) {
            var get = signer.presignGetObject(r -> r.signatureDuration(Duration.ofMinutes(1))
                    .getObjectRequest(b -> b.bucket(recordingBucket).key("recordings/video.mp4")));
            assertThat(get.url().getHost()).isEqualTo("aws-bucket.s3.ap-northeast-2.amazonaws.com");
            assertThat(get.url().getQuery()).contains("legacy-access");
        }
    }

    @Test
    void commonPropertiesTakePrecedenceAlsoOnAws() throws IOException {
        var env = legacyEnvironment().withProperty("OBJECT_STORAGE_BUCKET", "updated-bucket");
        assertThat(env.getProperty("object-storage.bucket")).isEqualTo("updated-bucket");
        assertThat(env.getProperty("object-storage.recording-bucket")).isEqualTo("updated-bucket");
    }

    @ParameterizedTest
    @ValueSource(strings = {"REGION", "BUCKET", "RECORDING_BUCKET", "ACCESS_KEY_ID", "SECRET_KEY"})
    void customEndpointRequiresEachStorageSettingEvenWhenAwsValuesExist(String name) throws IOException {
        var env = ociEnvironment(name);
        assertThatThrownBy(() -> new S3Config(env)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ociRejectsRecordingBucketThatMatchesPublicMediaBucket() throws IOException {
        var env = ociEnvironment().withProperty("OBJECT_STORAGE_RECORDING_BUCKET", "dev-bucket");
        assertThatThrownBy(() -> new S3Config(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("object-storage.recording-bucket");
    }

    @Test
    void ociRejectsRecordingBucketAsPublicUrl() throws IOException {
        var env = ociEnvironment().withProperty("OBJECT_STORAGE_MEDIA_BASE_URL",
                "https://objectstorage.ap-osaka-1.oraclecloud.com/n/example/b/dev-recordings/o/");
        assertThatThrownBy(() -> new S3Config(env)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("object-storage.media-base-url");
    }

    @Test
    void clientAndBothSignedUrlsUseOciEndpointAndBucketPath() throws IOException {
        var env = ociEnvironment();
        var config = new S3Config(env);
        String bucket = env.getRequiredProperty("object-storage.bucket");
        String recordingBucket = env.getRequiredProperty("object-storage.recording-bucket");
        String key = "post/video.mov";
        try (var client = config.s3Client(); var signer = config.s3Presigner()) {
            var url = client.utilities().getUrl(b -> b.bucket(bucket).key(key));
            var put = signer.presignPutObject(r -> r.signatureDuration(Duration.ofMinutes(5))
                    .putObjectRequest(b -> b.bucket(bucket).key(key).contentType("video/quicktime")));
            var get = signer.presignGetObject(r -> r.signatureDuration(Duration.ofMinutes(5))
                    .getObjectRequest(b -> b.bucket(recordingBucket).key("recordings/video.mp4")));
            for (var resolved : List.of(url, put.url(), get.url())) {
                assertThat(resolved.getHost()).isEqualTo(OCI_HOST);
            }
            assertThat(url.getPath()).isEqualTo("/dev-bucket/" + key);
            assertThat(put.url().getPath()).isEqualTo(url.getPath());
            assertThat(get.url().getPath()).isEqualTo("/dev-recordings/recordings/video.mp4");
            assertThat(put.signedHeaders()).containsKey("content-type");
            assertThat(get.isBrowserExecutable()).isTrue();
            assertThat(get.url().getQuery()).contains("dev-access", "ap-osaka-1");
        }
    }

    private MockEnvironment ociEnvironment(String... omitted) throws IOException {
        var env = legacyEnvironment();
        Map.of("ENDPOINT", "https://" + OCI_HOST, "BUCKET", "dev-bucket", "RECORDING_BUCKET", "dev-recordings",
                "REGION", "ap-osaka-1", "ACCESS_KEY_ID", "dev-access", "SECRET_KEY", "dev-secret",
                "MEDIA_BASE_URL", "https://objectstorage.ap-osaka-1.oraclecloud.com/n/example/b/dev-bucket/o/")
                .forEach((name, value) -> {
                    if (!List.of(omitted).contains(name)) env.setProperty("OBJECT_STORAGE_" + name, value);
                });
        return env;
    }

    private MockEnvironment legacyEnvironment() throws IOException {
        var env = new MockEnvironment()
                .withProperty("AWS_S3_BUCKET", "aws-bucket")
                .withProperty("AWS_ACCESS_KEY_ID", "legacy-access")
                .withProperty("AWS_SECRET_ACCESS_KEY", "legacy-secret");
        var source = new YamlPropertySourceLoader().load("app", new ClassPathResource("application.yaml")).getFirst();
        env.getPropertySources().addLast(source);
        return env;
    }
}
