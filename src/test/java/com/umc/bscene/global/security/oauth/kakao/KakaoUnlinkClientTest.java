package com.umc.bscene.global.security.oauth.kakao;

import com.umc.bscene.global.security.oauth.kakao.KakaoUnlinkClient.UnlinkResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * KakaoUnlinkClient 단위 테스트. 카카오 API 는 MockRestServiceServer 로 대신하고,
 * 기대하지 않은 호출은 서버가 AssertionError 를 던지므로 "호출하지 않는다"도 함께 검증된다.
 */
@DisplayName("KakaoUnlinkClient")
class KakaoUnlinkClientTest {

    private static final String ADMIN_KEY = "kakao-admin-key";
    private static final String KAKAO_USER_ID = "4210000001";

    private RestClient.Builder builder;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
    }

    private KakaoUnlinkClient client(String adminKey) {
        return new KakaoUnlinkClient(builder.build(), adminKey);
    }

    @Test
    @DisplayName("Admin 키와 회원번호로 연결 해제를 요청한다")
    void unlinksWithAdminKey() {
        server.expect(requestTo(KakaoUnlinkClient.UNLINK_URI))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "KakaoAK " + ADMIN_KEY))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().formDataContains(java.util.Map.of(
                        "target_id_type", "user_id",
                        "target_id", KAKAO_USER_ID)))
                .andRespond(withSuccess("{\"id\":" + KAKAO_USER_ID + "}", MediaType.APPLICATION_JSON));

        assertThat(client(ADMIN_KEY).unlink(KAKAO_USER_ID)).isEqualTo(UnlinkResult.UNLINKED);
        server.verify();
    }

    @Test
    @DisplayName("이미 연결이 끊긴 사용자(-101)는 해제된 것으로 본다")
    void alreadyUnlinked() {
        server.expect(requestTo(KakaoUnlinkClient.UNLINK_URI))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"msg\":\"NotRegisteredUserException\",\"code\":-101}"));

        assertThat(client(ADMIN_KEY).unlink(KAKAO_USER_ID)).isEqualTo(UnlinkResult.ALREADY_UNLINKED);
    }

    @Test
    @DisplayName("카카오 오류 응답이면 예외 없이 실패를 돌려준다")
    void failsWithoutThrowingOnErrorResponse() {
        server.expect(requestTo(KakaoUnlinkClient.UNLINK_URI))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"msg\":\"wrong admin key\",\"code\":-401}"));

        assertThat(client(ADMIN_KEY).unlink(KAKAO_USER_ID)).isEqualTo(UnlinkResult.FAILED);
    }

    @Test
    @DisplayName("카카오 서버 오류여도 예외 없이 실패를 돌려준다")
    void failsWithoutThrowingOnServerError() {
        server.expect(requestTo(KakaoUnlinkClient.UNLINK_URI)).andRespond(withServerError());

        assertThat(client(ADMIN_KEY).unlink(KAKAO_USER_ID)).isEqualTo(UnlinkResult.FAILED);
    }

    @Test
    @DisplayName("타임아웃이어도 예외 없이 실패를 돌려준다")
    void failsWithoutThrowingOnTimeout() {
        server.expect(requestTo(KakaoUnlinkClient.UNLINK_URI))
                .andRespond(withException(new SocketTimeoutException("timeout")));

        assertThat(client(ADMIN_KEY).unlink(KAKAO_USER_ID)).isEqualTo(UnlinkResult.FAILED);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    @DisplayName("Admin 키가 없으면 호출하지 않고 건너뛴다")
    void skipsWithoutAdminKey(String adminKey) {
        assertThat(client(adminKey).unlink(KAKAO_USER_ID)).isEqualTo(UnlinkResult.SKIPPED);
        server.verify();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"abc", "123&target_id=999", "-1", "１２３"})
    @DisplayName("회원번호가 숫자가 아니면 호출하지 않고 건너뛴다")
    void skipsInvalidUserId(String providerUid) {
        assertThat(client(ADMIN_KEY).unlink(providerUid)).isEqualTo(UnlinkResult.SKIPPED);
        server.verify();
    }
}
