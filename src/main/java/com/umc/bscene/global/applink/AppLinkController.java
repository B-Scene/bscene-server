package com.umc.bscene.global.applink;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 공유 링크(https://{도메인}/share/...)를 앱으로 여는 유니버설 링크(iOS)·앱 링크(Android) 지원.
 *
 * - 인증 파일 2개 : "이 도메인의 링크는 이 앱이 연다"를 OS 가 확인할 때 읽는 파일.
 *   OS 가 도메인 루트의 정해진 경로(/.well-known/...)로만 요청하므로 nginx 가 이 컨트롤러(/api/.well-known/...)로 넘겨 준다.
 * - 공유 링크 : 앱이 설치된 기기에서는 OS 가 링크를 가로채 앱을 열기 때문에 서버까지 오지 않는다.
 *   서버에 도착한 요청은 앱이 없는 경우이므로 스토어로 보낸다.
 *
 * 앱이 직접 호출하는 API 가 아니라서 공통 응답 형식(SuccessResponse)을 쓰지 않고 Swagger 문서에서도 제외한다.
 * 설정 값이 비어 있어도 서버는 뜨고, 인증 파일은 빈 목록을, 공유 링크는 안내 문구를 응답한다.
 */
@Hidden
@RestController
public class AppLinkController {

    // 앱이 열어야 하는 공유 링크 경로. 프론트의 Associated Domains·인텐트 필터 설정과 같아야 한다
    static final String SHARE_PATH_PATTERN = "/share/*";

    private static final String ANDROID_RELATION = "delegate_permission/common.handle_all_urls";

    private final String iosAppId;
    private final String iosStoreUrl;
    private final String androidPackageName;
    private final List<String> androidFingerprints;
    private final String androidStoreUrl;

    public AppLinkController(
            @Value("${app-link.ios.team-id:}") String iosTeamId,
            @Value("${app-link.ios.bundle-id:}") String iosBundleId,
            @Value("${app-link.ios.store-url:}") String iosStoreUrl,
            @Value("${app-link.android.package-name:}") String androidPackageName,
            @Value("${app-link.android.sha256-cert-fingerprints:}") String androidFingerprints,
            @Value("${app-link.android.store-url:}") String androidStoreUrl
    ) {
        // iOS 앱 ID 는 "{Team ID}.{번들 ID}" 형식이다. 둘 중 하나라도 없으면 만들 수 없다
        this.iosAppId = iosTeamId.isBlank() || iosBundleId.isBlank()
                ? ""
                : iosTeamId.trim() + "." + iosBundleId.trim();
        this.iosStoreUrl = iosStoreUrl.trim();
        this.androidPackageName = androidPackageName.trim();
        // 서명 키 지문은 여러 개일 수 있다 (릴리스 키, Play 앱 서명 키 등). 쉼표로 구분해 받는다
        this.androidFingerprints = Arrays.stream(androidFingerprints.split(","))
                .map(String::trim)
                .filter(fingerprint -> !fingerprint.isEmpty())
                .map(fingerprint -> fingerprint.toUpperCase(Locale.ROOT))
                .toList();
        this.androidStoreUrl = androidStoreUrl.trim();
    }

    // iOS 유니버설 링크 인증 파일. 확장자가 없는 경로지만 반드시 application/json 으로 응답해야 한다
    @GetMapping(value = "/.well-known/apple-app-site-association", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> appleAppSiteAssociation() {
        if (iosAppId.isEmpty()) {
            return Map.of("applinks", Map.of("details", List.of()));
        }
        // appIDs·components 는 iOS 13 이상, appID·paths 는 그 이전 버전이 읽는 형식이라 둘 다 넣는다
        Map<String, Object> detail = Map.of(
                "appIDs", List.of(iosAppId),
                "components", List.of(Map.of("/", SHARE_PATH_PATTERN)),
                "appID", iosAppId,
                "paths", List.of(SHARE_PATH_PATTERN)
        );
        return Map.of("applinks", Map.of("details", List.of(detail)));
    }

    // Android 앱 링크 인증 파일
    @GetMapping(value = "/.well-known/assetlinks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<Map<String, Object>> assetLinks() {
        if (androidPackageName.isEmpty() || androidFingerprints.isEmpty()) {
            return List.of();
        }
        return List.of(Map.of(
                "relation", List.of(ANDROID_RELATION),
                "target", Map.of(
                        "namespace", "android_app",
                        "package_name", androidPackageName,
                        "sha256_cert_fingerprints", androidFingerprints
                )
        ));
    }

    // 공연 공유 링크. 앱이 없는 기기에서 눌렀을 때만 서버로 온다 → 기기 종류에 맞는 스토어로 보낸다
    // 공연이 실제로 있는지는 확인하지 않는다. 스토어로 보내는 데 필요 없고, 로그인 없이 열리는 경로라 DB 조회를 붙이지 않는다
    @GetMapping("/share/performances/{performanceId}")
    public ResponseEntity<String> sharePerformance(
            @PathVariable Long performanceId,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent
    ) {
        String storeUrl = resolveStoreUrl(userAgent);
        if (storeUrl.isEmpty()) {
            // PC 등 스토어로 보낼 수 없는 기기이거나, 스토어 주소가 아직 설정되지 않은 경우
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                    .body(GUIDE_PAGE);
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .cacheControl(CacheControl.noStore())
                .location(URI.create(storeUrl))
                .build();
    }

    private String resolveStoreUrl(String userAgent) {
        if (userAgent == null) {
            return "";
        }
        String agent = userAgent.toLowerCase(Locale.ROOT);
        if (agent.contains("iphone") || agent.contains("ipad") || agent.contains("ipod")) {
            return iosStoreUrl;
        }
        if (agent.contains("android")) {
            return androidStoreUrl;
        }
        return "";
    }

    // 요청 값을 넣지 않는 고정 문구라 이스케이프할 내용이 없다
    private static final String GUIDE_PAGE = """
            <!doctype html>
            <html lang="ko">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>B:Scene</title>
            </head>
            <body style="font-family: sans-serif; text-align: center; padding: 48px 16px;">
              <h1>B:Scene</h1>
              <p>이 공연은 B:Scene 앱에서 확인할 수 있어요.</p>
              <p>모바일에서 B:Scene 앱을 설치한 뒤 링크를 다시 눌러 주세요.</p>
            </body>
            </html>
            """;
}
