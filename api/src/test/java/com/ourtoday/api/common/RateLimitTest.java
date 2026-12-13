package com.ourtoday.api.common;

import com.ourtoday.api.auth.JwtTokenProvider;
import com.ourtoday.api.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.rate-limit.enabled=true")
@AutoConfigureMockMvc
@Transactional
class RateLimitTest {

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired JwtTokenProvider tokenProvider;

    @Test
    void 초대코드_합류는_사용자당_10분에_10번까지() throws Exception {
        String attacker = newUserToken();
        for (int i = 0; i < 10; i++) {
            join(attacker, "ZZZZZZ").andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.error.code").value(org.hamcrest.Matchers.not("TOO_MANY_REQUESTS")));
        }
        join(attacker, "ZZZZZZ").andExpect(status().isTooManyRequests())
            .andExpect(header().string("Retry-After", "600"))
            .andExpect(jsonPath("$.error.code").value("TOO_MANY_REQUESTS"));

        // 다른 사용자는 영향 없음
        join(newUserToken(), "ZZZZZZ").andExpect(jsonPath("$.error.code").value(org.hamcrest.Matchers.not("TOO_MANY_REQUESTS")));
    }

    @Test
    void 로그인_재발급은_IP당_분당_120번까지() throws Exception {
        for (int i = 0; i < 120; i++) {
            refresh("garbage", "10.0.0.1").andExpect(status().isUnauthorized());
        }
        refresh("garbage", "10.0.0.1").andExpect(status().isTooManyRequests());
        refresh("garbage", "10.0.0.2").andExpect(status().isUnauthorized());
    }

    private ResultActions join(String token, String code) throws Exception {
        return mvc.perform(post("/api/v1/couples/join").header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"inviteCode\":\"" + code + "\"}"));
    }

    private ResultActions refresh(String token, String ip) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh").with(r -> {
                r.setRemoteAddr(ip);
                return r;
            })
            .contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"" + token + "\"}"));
    }

    private String newUserToken() {
        UUID id = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        return "Bearer " + tokenProvider.generateAccessToken(id);
    }
}
