package com.umc.bscene.global.applink;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// 유니버설 링크·앱 링크 인증 파일과 공유 링크 리다이렉트 단위테스트.
class AppLinkControllerTest {

    private static final String IOS_STORE = "https://apps.apple.com/kr/app/bscene/id1234567890";
    private static final String ANDROID_STORE = "https://play.google.com/store/apps/details?id=com.bscene.mobile";
    private static final String IPHONE_AGENT =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148";
    private static final String ANDROID_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36";

    private AppLinkController configured() {
        return new AppLinkController(
                "TEAM123456", "com.bscene.mobile", IOS_STORE,
                "com.bscene.mobile", " aa:bb:cc , DD:EE:FF ", ANDROID_STORE);
    }

    private AppLinkController notConfigured() {
        return new AppLinkController("", "", "", "", "", "");
    }

    // ---------- iOS 인증 파일 ----------

    @Test
    @SuppressWarnings("unchecked")
    void iOS_인증_파일은_앱_ID와_공유_경로를_담는다() {
        Map<String, Object> applinks = (Map<String, Object>) configured().appleAppSiteAssociation().get("applinks");
        List<Map<String, Object>> details = (List<Map<String, Object>>) applinks.get("details");

        assertThat(details).hasSize(1);
        Map<String, Object> detail = details.get(0);
        // iOS 13 이상이 읽는 형식
        assertThat(detail.get("appIDs")).isEqualTo(List.of("TEAM123456.com.bscene.mobile"));
        assertThat(detail.get("components")).isEqualTo(List.of(Map.of("/", "/share/*")));
        // 그 이전 버전이 읽는 형식
        assertThat(detail.get("appID")).isEqualTo("TEAM123456.com.bscene.mobile");
        assertThat(detail.get("paths")).isEqualTo(List.of("/share/*"));
    }

    @Test
    void iOS_설정이_하나라도_비어_있으면_빈_목록을_응답한다() {
        AppLinkController missingBundleId =
                new AppLinkController("TEAM123456", " ", IOS_STORE, "", "", "");

        assertThat(notConfigured().appleAppSiteAssociation())
                .isEqualTo(Map.of("applinks", Map.of("details", List.of())));
        assertThat(missingBundleId.appleAppSiteAssociation())
                .isEqualTo(Map.of("applinks", Map.of("details", List.of())));
    }

    // ---------- Android 인증 파일 ----------

    @Test
    @SuppressWarnings("unchecked")
    void Android_인증_파일은_패키지명과_지문_목록을_담는다() {
        List<Map<String, Object>> statements = configured().assetLinks();

        assertThat(statements).hasSize(1);
        assertThat(statements.get(0).get("relation"))
                .isEqualTo(List.of("delegate_permission/common.handle_all_urls"));
        Map<String, Object> target = (Map<String, Object>) statements.get(0).get("target");
        assertThat(target.get("namespace")).isEqualTo("android_app");
        assertThat(target.get("package_name")).isEqualTo("com.bscene.mobile");
        // 쉼표로 나눈 지문은 공백을 떼고 대문자로 맞춘다
        assertThat(target.get("sha256_cert_fingerprints")).isEqualTo(List.of("AA:BB:CC", "DD:EE:FF"));
    }

    @Test
    void Android_패키지명이나_지문이_없으면_빈_목록을_응답한다() {
        AppLinkController missingFingerprint =
                new AppLinkController("", "", "", "com.bscene.mobile", " , ", ANDROID_STORE);

        assertThat(notConfigured().assetLinks()).isEmpty();
        assertThat(missingFingerprint.assetLinks()).isEmpty();
    }

    // ---------- 공유 링크 ----------

    @Test
    void iOS_기기는_App_Store로_보낸다() {
        ResponseEntity<String> response = configured().sharePerformance(1L, IPHONE_AGENT);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(response.getHeaders().getLocation()).isEqualTo(URI.create(IOS_STORE));
    }

    @Test
    void Android_기기는_Play_Store로_보낸다() {
        ResponseEntity<String> response = configured().sharePerformance(1L, ANDROID_AGENT);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(response.getHeaders().getLocation()).isEqualTo(URI.create(ANDROID_STORE));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Safari/605.1.15",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36",
            "curl/8.7.1"
    })
    void 스토어로_보낼_수_없는_기기는_안내_문구를_응답한다(String userAgent) {
        ResponseEntity<String> response = configured().sharePerformance(1L, userAgent);

        assertGuidePage(response);
    }

    @Test
    void User_Agent가_없어도_안내_문구를_응답한다() {
        assertGuidePage(configured().sharePerformance(1L, null));
    }

    @Test
    void 스토어_주소가_설정되지_않았으면_모바일_기기에도_안내_문구를_응답한다() {
        assertGuidePage(notConfigured().sharePerformance(1L, IPHONE_AGENT));
        assertGuidePage(notConfigured().sharePerformance(1L, ANDROID_AGENT));
    }

    private void assertGuidePage(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getLocation()).isNull();
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.TEXT_HTML)).isTrue();
        assertThat(response.getBody()).contains("B:Scene 앱에서 확인할 수 있어요");
    }
}
