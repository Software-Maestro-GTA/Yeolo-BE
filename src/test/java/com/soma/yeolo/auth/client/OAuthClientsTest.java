package com.soma.yeolo.auth.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Jwks;
import java.security.KeyPair;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

class OAuthClientsTest {

    private static final String GOOGLE_WEB = "https://web.test/api/session/google/callback";
    private static final String APPLE_WEB = "https://web.test/api/session/apple/callback";
    private static final String APPLE_ISSUER = "https://appleid.apple.com";
    private static final String APPLE_JWKS = APPLE_ISSUER + "/auth/keys";
    private static final String APPLE_TOKEN = APPLE_ISSUER + "/auth/token";
    private static final String APP_ID = "test.app";
    private static final String SERVICES_ID = "test.web";
    private static final KeyPair CLIENT_KEYS = Jwts.SIG.ES256.keyPair().build();
    private static final KeyPair APPLE_KEYS = Jwts.SIG.RS256.keyPair().build();

    private MockRestServiceServer server;
    private GoogleOAuthClient google;
    private AppleOAuthClient apple;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient rest = builder.build();
        // 운영 설정과 같은 프로퍼티 바인딩으로 쉼표로 구분된 허용 목록을 확인한다.
        var settings = new MapConfigurationPropertySource(Map.of(
                "google.oauth.client-id", "server-id",
                "google.oauth.client-secret", "dummy",
                "google.oauth.redirect-uris.ios", "ios-app",
                "google.oauth.redirect-uris.android", "android-app",
                "google.oauth.redirect-uris.web", GOOGLE_WEB + ",http://localhost:3000/api/session/google/callback",
                "google.oauth.token-uri", "https://google.test/token",
                "google.oauth.userinfo-uri", "https://google.test/userinfo"));
        google = new GoogleOAuthClient(rest, new Binder(settings).bind("google.oauth", GoogleOAuthProperties.class).get());
        var redirects = new OAuthRedirectUris(Set.of("ios-app"), Set.of(),
                Set.of(APPLE_WEB, "http://web.test/api/session/apple/callback"));
        apple = new AppleOAuthClient(rest, new AppleOAuthProperties(APP_ID, SERVICES_ID, redirects,
                "team-id", "key-id", Base64.getEncoder().encodeToString(CLIENT_KEYS.getPrivate().getEncoded()),
                APPLE_TOKEN, APPLE_JWKS, APPLE_ISSUER));
    }

    @ParameterizedTest
    @CsvSource({
            "IOS,ios-app",
            "ANDROID,android-app",
            "WEB," + GOOGLE_WEB,
            "WEB,http://localhost:3000/api/session/google/callback"
    })
    void Google은_같은_서버용_클라이언트로_플랫폼에_등록된_URI를_그대로_교환한다(
            ClientPlatform platform, String redirectUri) {
        server.expect(requestTo("https://google.test/token"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of(
                        "code", "code", "client_id", "server-id", "client_secret", "dummy",
                        "redirect_uri", redirectUri, "grant_type", "authorization_code")))
                .andRespond(withSuccess("{\"access_token\":\"provider-token\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://google.test/userinfo"))
                .andExpect(header("Authorization", "Bearer provider-token"))
                .andRespond(withSuccess("{\"sub\":\"account\",\"email_verified\":true}", MediaType.APPLICATION_JSON));

        assertThat(google.authenticate("code", redirectUri, platform).sub()).isEqualTo("account");
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({
            "IOS," + GOOGLE_WEB,
            "IOS,android-app",
            "WEB,ios-app",
            "WEB," + GOOGLE_WEB + "/",
            "WEB," + GOOGLE_WEB + "?extra=1",
            "WEB,https://unregistered.test/api/session/google/callback"
    })
    void Google은_일치하지_않는_URI를_코드_교환_전에_거절한다(ClientPlatform platform, String uri) {
        assertThatThrownBy(() -> google.authenticate("code", uri, platform))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_REDIRECT_URI));
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({"WEB,ios-app", "IOS," + APPLE_WEB, "WEB,http://web.test/api/session/apple/callback"})
    void Apple은_idToken이_있어도_플랫폼과_HTTPS_웹_콜백을_먼저_확인한다(ClientPlatform platform, String uri) {
        assertThatThrownBy(() -> apple.authenticate("code", uri, "provided", platform))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_REDIRECT_URI));
        server.verify();
    }

    @Test
    void Apple_웹은_전달된_idToken을_무시하고_Services_ID로_교환한다() {
        expectExchange(SERVICES_ID, APPLE_WEB, validToken(SERVICES_ID));
        expectAppleKeys();
        var user = apple.authenticate("code", APPLE_WEB, "untrusted", ClientPlatform.WEB);
        assertThat(user.sub()).isEqualTo("apple-user");
        server.verify();
    }

    @Test
    void Apple_웹은_앱용_대상으로_발급된_토큰을_거절한다() {
        expectExchange(SERVICES_ID, APPLE_WEB, validToken(APP_ID));
        expectAppleKeys();
        assertThatThrownBy(() -> apple.authenticate("code", APPLE_WEB, null, ClientPlatform.WEB))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.APPLE_AUTH_FAILED));
        server.verify();
    }

    @Test
    void Apple_앱은_idToken이_없으면_App_ID로_교환한다() {
        expectExchange(APP_ID, "ios-app", validToken(APP_ID));
        expectAppleKeys();
        assertThat(apple.authenticate("code", "ios-app", null, ClientPlatform.IOS).sub()).isEqualTo("apple-user");
        server.verify();
    }

    @Test
    void Apple_앱은_제공한_idToken을_직접_검증한다() {
        expectAppleKeys();
        var user = apple.authenticate("code", "ios-app", validToken(APP_ID), ClientPlatform.IOS);
        assertThat(user.sub()).isEqualTo("apple-user");
        server.verify();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidAppTokens")
    void Apple_앱은_서명_또는_클레임_오류를_401로_거절한다(String reason, String token) {
        expectAppleKeys();
        assertThatThrownBy(() -> apple.authenticate("code", "ios-app", token, ClientPlatform.IOS))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.APPLE_AUTH_FAILED));
        server.verify();
    }

    private static Stream<Arguments> invalidAppTokens() {
        Instant future = Instant.now().plusSeconds(3600);
        return Stream.of(
                Arguments.of("다른 서명키", sign(Jwts.SIG.RS256.keyPair().build(), APPLE_ISSUER, APP_ID, future)),
                Arguments.of("잘못된 발급자", sign(APPLE_KEYS, "other", APP_ID, future)),
                Arguments.of("웹용 대상", validToken(SERVICES_ID)),
                Arguments.of("만료", sign(APPLE_KEYS, APPLE_ISSUER, APP_ID, Instant.now().minusSeconds(60))),
                Arguments.of("만료 시각 누락", sign(APPLE_KEYS, APPLE_ISSUER, APP_ID, null)));
    }

    @Test
    void Apple_웹은_코드_교환에_실패하면_입력한_유효한_토큰으로_대체하지_않는다() {
        server.expect(requestTo(APPLE_TOKEN)).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> apple.authenticate("invalid", APPLE_WEB, validToken(SERVICES_ID), ClientPlatform.WEB))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_APPLE_CODE));
        server.verify();
    }

    private void expectExchange(String clientId, String redirectUri, String token) {
        server.expect(requestTo(APPLE_TOKEN))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().formDataContains(Map.of("code", "code", "client_id", clientId,
                        "redirect_uri", redirectUri, "grant_type", "authorization_code")))
                .andExpect(request -> {
                    String form = ((MockClientHttpRequest) request).getBodyAsString();
                    String secret = UriComponentsBuilder.newInstance().query(form).build()
                            .getQueryParams().getFirst("client_secret");
                    var signed = Jwts.parser().verifyWith(CLIENT_KEYS.getPublic())
                            .requireIssuer("team-id").requireAudience(APPLE_ISSUER).requireSubject(clientId)
                            .build().parseSignedClaims(secret);
                    assertThat(signed.getHeader().getKeyId()).isEqualTo("key-id");
                })
                .andRespond(withSuccess("{\"id_token\":\"" + token + "\"}", MediaType.APPLICATION_JSON));
    }

    private void expectAppleKeys() {
        var key = Jwks.builder().key(APPLE_KEYS.getPublic()).id("apple-key").build();
        server.expect(requestTo(APPLE_JWKS)).andRespond(withSuccess(
                "{\"keys\":[" + Jwks.json(key) + "]}", MediaType.APPLICATION_JSON));
    }

    private static String validToken(String audience) {
        return sign(APPLE_KEYS, APPLE_ISSUER, audience, Instant.now().plusSeconds(3600));
    }

    private static String sign(KeyPair keys, String issuer, String audience, Instant expiry) {
        return Jwts.builder().header().keyId("apple-key").and()
                .issuer(issuer).subject("apple-user").audience().add(audience).and()
                .expiration(expiry == null ? null : Date.from(expiry))
                .signWith(keys.getPrivate(), Jwts.SIG.RS256).compact();
    }
}
