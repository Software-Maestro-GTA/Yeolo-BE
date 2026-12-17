package com.soma.yeolo.global.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.soma.yeolo.auth.controller.AuthController;
import com.soma.yeolo.auth.service.AuthService;
import com.soma.yeolo.global.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = AuthController.class, properties = {
        "app.min-version.ios=1.3.0", "app.min-version.android=1.10.2"})
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, RestAuthenticationEntryPoint.class})
class AppVersionFilterTest {
    @Autowired MockMvc mvc;
    @MockitoBean AuthService auth;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoBean ActiveSessionChecker sessions;

    @Test
    void 최소_버전_설정이_잘못되면_서버_시작_시_거절한다() {
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> new AppVersionFilter("1.3", "1.3.0"))
                .withMessageContaining("APP_MIN_VERSION_IOS");
    }

    @ParameterizedTest
    @CsvSource({
            "ios,1.2.1,426", "ios,1.3.0,401", "ios,1.10.0,401", "ios,2.0.0,401",
            "android,1.9.9,426", "android,1.10.1,426", "android,1.10.2,401",
            "ios,1.3,426", "ios,1.3.0-beta,426", "ios,99999999999999999999.0.0,426",
            "web,1.2.1,401"})
    void 버전을_숫자로_비교하고_통과한_요청은_기존_인증을_적용한다(String platform, String version, int expected)
            throws Exception {
        mvc.perform(post("/api/auth/logout").header("X-Client-Platform", platform)
                .header("X-App-Version", version)).andExpect(status().is(expected));
    }
}
