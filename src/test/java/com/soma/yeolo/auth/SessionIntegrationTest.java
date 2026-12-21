package com.soma.yeolo.auth;

import static com.soma.yeolo.auth.ClientPlatform.ANDROID;
import static com.soma.yeolo.auth.ClientPlatform.IOS;
import static com.soma.yeolo.auth.ClientPlatform.WEB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.auth.client.GoogleOAuthClient;
import com.soma.yeolo.auth.client.dto.GoogleUserInfo;
import com.soma.yeolo.auth.service.RefreshTokenService;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.security.JwtProperties;
import com.soma.yeolo.global.security.JwtTokenProvider;
import com.soma.yeolo.global.security.SessionIdentity;
import com.soma.yeolo.global.security.TokenHasher;
import com.soma.yeolo.user.client.ProfileImageStorage;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 외부 OAuth와 이미지 저장소만 격리하고, 요청별 트랜잭션이 커밋된 후 실제 JWT로 다시 접근한다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:sessions;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class SessionIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtProperties jwt;
    @Autowired RefreshTokenService sessions;
    @MockitoBean GoogleOAuthClient google;
    @MockitoBean ProfileImageStorage images;

    private record Tokens(ClientPlatform platform, UUID userId, UUID sid, String access, String refresh, String jti) {}

    @Test
    void 최소_버전_미만이면_공개_API와_인증과_SSE_모두_처리_전에_426을_반환한다() throws Exception {
        for (var request : List.of(get("/api/locations/countries"), post("/api/auth/google"),
                post("/api/auth/refresh"), get("/api/courses"), post("/api/courses"),
                post("/api/users/me/taste-profile/analysis"),
                get("/api/courses/generation/{id}/events", UUID.randomUUID()),
                get("/api/users/me/taste-profile/analysis/{id}/events", UUID.randomUUID()),
                post("/api/share-links/token/accept"))) {
            mvc.perform(request.header("X-Client-Platform", "ios").header("X-App-Version", "1.2.1")
                            .accept(MediaType.TEXT_EVENT_STREAM))
                    .andExpect(status().is(426))
                    .andExpect(request().asyncNotStarted())
                    .andExpect(jsonPath("$.status").value(426))
                    .andExpect(jsonPath("$.message").value("최신 버전으로 업데이트해주세요."))
                    .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
        }
    }

    @Test
    void 업데이트_요구는_기존_세션과_갱신_토큰을_변경하지_않는다() throws Exception {
        var phone = login("upgrade", IOS);
        mvc.perform(post("/api/auth/refresh").header("X-Client-Platform", "ios")
                        .header("X-App-Version", "1.2.1").header("Authorization", "Bearer " + phone.refresh))
                .andExpect(status().is(426));
        assertActive(phone);
    }

    @Test
    void 앱은_버전이_필요하고_웹과_공유_미리보기는_제외한다() throws Exception {
        String countries = "/api/locations/countries";
        mvc.perform(get(countries).header("X-Client-Platform", "android")).andExpect(status().is(426));
        mvc.perform(get(countries).header("X-App-Version", "1.2.1")).andExpect(status().is(426));
        mvc.perform(get(countries).header("X-Client-Platform", "web")).andExpect(status().isOk());
        mvc.perform(get("/api/share-links/missing").header("X-Client-Platform", "ios")
                .header("X-App-Version", "1.2.1")).andExpect(status().isNotFound());
    }

    @Test
    void 현재_세션의_만료된_액세스만_만료_코드를_주고_토큰_용도와_서명을_검증한다() throws Exception {
        var phone = login("token-expiry", IOS);
        var session = new SessionIdentity(phone.userId, phone.sid);
        var expired = new JwtTokenProvider(new JwtProperties(jwt.secret(), -60000, -60000));
        String access = expired.createAccessToken(session);
        String refresh = expired.createRefreshToken(session).token();
        String path = "/api/users/me/language";
        mvc.perform(get(path).header("Authorization", "Bearer " + access)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.data.code").value("ACCESS_TOKEN_EXPIRED"));
        for (String invalid : List.of(refresh, phone.refresh, "bad.token", access.substring(0, access.lastIndexOf('.') + 1) + "AAAA")) {
            mvc.perform(get(path).header("Authorization", "Bearer " + invalid)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
        }
        for (String invalid : List.of(refresh, phone.access, "bad.token")) {
            mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer " + invalid))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.data.code").value("INVALID_REFRESH_TOKEN"));
        }
        mvc.perform(get("/api/locations/countries").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk());
        assertActive(phone);
    }

    @Test
    void 전체_로그아웃과_회원탈퇴를_다른_기기의_보호_요청과_갱신에서_구분한다() throws Exception {
        for (boolean withdraw : List.of(false, true)) {
            var phone = login("end-" + withdraw, ANDROID);
            var browser = login("end-" + withdraw, WEB);
            var end = withdraw ? delete("/api/users/me") : post("/api/auth/logout-all");
            mvc.perform(authorized(end, phone)).andExpect(status().isOk());
            String expected = withdraw ? "ACCOUNT_WITHDRAWN" : "SESSION_REVOKED";
            mvc.perform(authorized(get("/api/users/me/language"), browser)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.data.code").value(expected));
            mvc.perform(refresh(browser)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.data.code").value(expected));
        }
    }

    @Test
    void 동시에_첫_로그인한_앱과_웹은_하나의_계정에_서로_다른_세션을_받는다() throws Exception {
        var results = race(loginRequest("first", IOS), loginRequest("first", WEB));
        assertThat(results).extracting(r -> r.getResponse().getStatus()).containsExactly(200, 200);
        var phone = tokens(results.getFirst(), IOS);
        var browser = tokens(results.getLast(), WEB);
        assertThat(phone.userId).isEqualTo(browser.userId);
        assertThat(phone.sid).isNotEqualTo(browser.sid);
        assertActive(phone);
        assertActive(browser);
    }

    @Test
    void 일일_정리는_만료된_세션만_삭제한다() throws Exception {
        var expired = login("cleanup", IOS);
        var active = login("cleanup", WEB);
        jdbc.update("update refresh_tokens set expires_at = ? where id = ?", Instant.now().minusSeconds(1), expired.sid);
        sessions.cleanExpired();
        assertRevoked(expired);
        assertActive(active);
    }

    @Test
    void 같은_플랫폼도_독립적으로_로그인하고_갱신과_로그아웃은_해당_세션에만_적용된다() throws Exception {
        var phone = login("devices", IOS);
        var tablet = login("devices", IOS);
        var browser = login("devices", WEB);
        assertThat(phone.userId).isEqualTo(tablet.userId).isEqualTo(browser.userId);
        assertThat(List.of(phone.sid, tablet.sid, browser.sid)).doesNotHaveDuplicates();
        assertStored(phone);
        assertStored(tablet);
        assertStored(browser);

        // 실제로 기다리지 않고 DB 세션의 잔여 시간을 줄여 갱신 시 만료가 연장되는지 확인한다.
        jdbc.update("update refresh_tokens set expires_at = ? where id = ?", Instant.now().plusSeconds(60), phone.sid);
        var renewed = rotate(phone);
        assertThat(renewed.sid).isEqualTo(phone.sid);
        assertThat(renewed.access).isNotEqualTo(phone.access);
        assertThat(renewed.jti).isNotEqualTo(phone.jti);
        assertStored(renewed);
        mvc.perform(refresh(phone)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.data.code").value("INVALID_REFRESH_TOKEN"));

        // 구버전 클라이언트가 본문에 다른 세션의 토큰을 보내도 종료 대상은 Access Token이 결정한다.
        mvc.perform(authorized(post("/api/auth/logout"), renewed).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + tablet.refresh + "\"}"))
                .andExpect(status().isOk());
        assertRejected(phone);
        assertRevoked(renewed);
        mvc.perform(authorized(post("/api/auth/logout"), renewed)).andExpect(status().isUnauthorized());
        for (String path : List.of("/api/courses/generation/{id}/events",
                "/api/users/me/taste-profile/analysis/{id}/events")) {
            mvc.perform(authorized(get(path, UUID.randomUUID()), renewed).accept(MediaType.TEXT_EVENT_STREAM))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.data.code").value("SESSION_REVOKED"));
        }
        assertActive(tablet);
        assertActive(browser);
    }

    @Test
    void 전체_로그아웃은_다른_사용자나_이후_새_로그인에_영향을_주지_않는다() throws Exception {
        var phone = login("all", ANDROID);
        var browser = login("all", WEB);
        var other = login("neighbor", WEB);
        mvc.perform(authorized(post("/api/auth/logout-all"), browser)).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("전체 기기 로그아웃 성공"));
        assertRevoked(phone);
        assertRevoked(browser);
        mvc.perform(authorized(post("/api/auth/logout-all"), browser)).andExpect(status().isUnauthorized());
        assertActive(other);
        var next = login("all", ANDROID);
        assertThat(next.userId).isEqualTo(phone.userId);
        assertThat(next.sid).isNotEqualTo(phone.sid);
        assertActive(next);
    }

    @Test
    void 탈퇴가_롤백되면_모든_세션도_유지된다() throws Exception {
        var phone = login("rollback", IOS);
        var browser = login("rollback", WEB);
        doThrow(new BusinessException(ErrorCode.PROFILE_IMAGE_DELETE_FAILED)).when(images).deleteAll(phone.userId);
        mvc.perform(authorized(delete("/api/users/me"), phone)).andExpect(status().isInternalServerError());
        assertActive(phone);
        assertActive(browser);
    }

    @Test
    void 서명이_유효해도_만료된_세션과_비활성_계정_및_소유자가_다른_세션은_거절한다() throws Exception {
        var expired = login("expired", IOS);
        jdbc.update("update refresh_tokens set expires_at = ? where id = ?", Instant.now().minusSeconds(1), expired.sid);
        assertRejected(expired);
        var inactive = login("inactive", WEB);
        jdbc.update("update users set status = 'inactive' where id = ?", inactive.userId);
        assertRejected(inactive);
        mvc.perform(loginRequest("inactive", ANDROID)).andExpect(status().isUnauthorized());
        var mismatch = login("mismatch", ANDROID);
        jdbc.update("update refresh_tokens set user_id = ? where id = ?", expired.userId, mismatch.sid);
        assertRejected(mismatch);
        for (var ambiguous : List.of(mismatch, inactive)) {
            mvc.perform(authorized(get("/api/users/me/language"), ambiguous)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
        }
    }

    @Test
    void 같은_토큰의_동시_갱신은_한_건만_성공하고_새_토큰은_사용할_수_있다() throws Exception {
        var original = login("double", ANDROID);
        var results = race(refresh(original), refresh(original));
        assertThat(results).extracting(r -> r.getResponse().getStatus()).containsExactlyInAnyOrder(200, 401);
        var success = results.stream().filter(r -> r.getResponse().getStatus() == 200).findFirst().orElseThrow();
        var rotated = tokens(success, ANDROID);
        assertThat(rotated.sid).isEqualTo(original.sid);
        assertActive(rotated);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/auth/logout", "/api/auth/logout-all", "/api/users/me"})
    void 갱신과_세션_종료가_겹쳐도_세션을_다시_생성하지_않는다(String path) throws Exception {
        var phone = login(path, IOS);
        var browser = login(path, WEB);
        var end = path.equals("/api/users/me") ? delete(path) : post(path);
        var results = race(refresh(phone), authorized(end, phone));
        assertThat(results.getLast().getResponse().getStatus()).isEqualTo(200);
        var refreshResult = results.getFirst();
        assertThat(refreshResult.getResponse().getStatus()).isIn(200, 401);
        if (refreshResult.getResponse().getStatus() == 200) {
            assertRejected(tokens(refreshResult, IOS));
        }
        assertRevoked(phone);
        if (path.equals("/api/auth/logout")) {
            assertActive(browser);
        } else {
            assertRevoked(browser);
        }
    }

    private List<MvcResult> race(MockHttpServletRequestBuilder a, MockHttpServletRequestBuilder b) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var requests = List.of(a, b).stream().map(request -> executor.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return mvc.perform(request).andReturn();
            })).toList();
            return List.of(requests.getFirst().get(10, TimeUnit.SECONDS), requests.getLast().get(10, TimeUnit.SECONDS));
        }
    }

    private Tokens login(String subject, ClientPlatform platform) throws Exception {
        return tokens(mvc.perform(loginRequest(subject, platform)).andExpect(status().isOk()).andReturn(), platform);
    }

    private MockHttpServletRequestBuilder loginRequest(String subject, ClientPlatform platform) {
        String code = UUID.randomUUID().toString();
        String uri = platform == WEB ? "https://example.org/api/session/google/callback" : "yeolo-app";
        when(google.authenticate(code, uri, platform))
                .thenReturn(new GoogleUserInfo(subject, "user@example.org", "user", null, true));
        return client(post("/api/auth/google"), platform).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"redirectUri\":\"" + uri + "\"}");
    }

    private Tokens tokens(MvcResult result, ClientPlatform platform) throws Exception {
        var data = new ObjectMapper().readTree(result.getResponse().getContentAsByteArray()).get("data");
        String access = data.get("accessToken").asText();
        String refresh = data.get("refreshToken").asText();
        var key = Keys.hmacShaKeyFor(jwt.secret().getBytes(StandardCharsets.UTF_8));
        var parser = Jwts.parser().verifyWith(key).build();
        var a = parser.parseSignedClaims(access).getPayload();
        var r = parser.parseSignedClaims(refresh).getPayload();
        assertThat(a.get("type")).isEqualTo("access");
        assertThat(r.get("type")).isEqualTo("refresh");
        assertThat(a.getSubject()).isEqualTo(r.getSubject());
        assertThat(a.get("sid")).isEqualTo(r.get("sid"));
        assertThat(r.getId()).isNotBlank();
        return new Tokens(platform, UUID.fromString(a.getSubject()), UUID.fromString(a.get("sid", String.class)),
                access, refresh, r.getId());
    }

    private void assertStored(Tokens tokens) {
        assertThat(jdbc.queryForObject("""
                select count(*) from refresh_tokens where id = ? and user_id = ? and platform = ?
                and token_hash = ? and expires_at > ?
                """, Integer.class, tokens.sid, tokens.userId, tokens.platform.value(), TokenHasher.sha256Hex(tokens.refresh),
                Instant.now().plusSeconds(13 * 86400L))).isOne();
    }

    private void assertRevoked(Tokens tokens) throws Exception {
        assertThat(jdbc.queryForObject("select count(*) from refresh_tokens where id = ?", Integer.class, tokens.sid))
                .isZero();
        assertRejected(tokens);
    }

    private void assertRejected(Tokens tokens) throws Exception {
        mvc.perform(authorized(get("/api/users/me/language"), tokens)).andExpect(status().isUnauthorized());
        mvc.perform(refresh(tokens)).andExpect(status().isUnauthorized());
    }

    private void assertActive(Tokens tokens) throws Exception {
        mvc.perform(authorized(get("/api/users/me/language"), tokens)).andExpect(status().isOk());
        assertStored(rotate(tokens));
    }

    private Tokens rotate(Tokens tokens) throws Exception {
        return tokens(mvc.perform(refresh(tokens)).andExpect(status().isOk()).andReturn(), tokens.platform);
    }

    private MockHttpServletRequestBuilder refresh(Tokens tokens) {
        return client(post("/api/auth/refresh"), tokens.platform).header("Authorization", "Bearer " + tokens.refresh);
    }

    private MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request, Tokens tokens) {
        return client(request, tokens.platform).header("Authorization", "Bearer " + tokens.access);
    }

    private MockHttpServletRequestBuilder client(MockHttpServletRequestBuilder request, ClientPlatform platform) {
        if (platform != WEB) {
            request.header("X-App-Version", "1.3.0");
        }
        return request.header("X-Client-Platform", platform.value());
    }
}
