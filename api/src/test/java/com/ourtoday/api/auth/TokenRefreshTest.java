package com.ourtoday.api.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TokenRefreshTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired JwtTokenProvider tokenProvider;
    @Autowired RefreshTokenService refreshTokenService;

    @Test
    void 리프레시_토큰으로_새_토큰을_받고_API_를_호출한다() throws Exception {
        UUID userId = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        JsonNode tokens = objectMapper.readTree(refresh(tokenProvider.generateRefreshToken(userId))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());

        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + tokens.get("accessToken").asText()))
            .andExpect(status().isOk());
        refresh(tokens.get("refreshToken").asText()).andExpect(status().isOk());
    }

    @Test
    void 리프레시_토큰은_API_호출에_못_쓰고_액세스_토큰은_재발급에_못_쓴다() throws Exception {
        UUID userId = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();

        mvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + tokenProvider.generateRefreshToken(userId)))
            .andExpect(status().isUnauthorized());
        refresh(tokenProvider.generateAccessToken(userId)).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
        refresh("garbage").andExpect(status().isUnauthorized());
    }

    @Test
    void 없는_사용자의_리프레시_토큰은_401() throws Exception {
        refresh(tokenProvider.generateRefreshToken(UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void 로그아웃하면_그_세션의_리프레시_토큰은_더_못_쓴다() throws Exception {
        UUID userId = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        String token = refreshTokenService.issue(userId).refreshToken();
        String rotated = json(refresh(token).andExpect(status().isOk())).get("refreshToken").asText();

        logout(rotated).andExpect(status().isNoContent());

        // 같은 세션이면 회전 전 토큰도 함께 끊김
        refresh(rotated).andExpect(status().isUnauthorized());
        refresh(token).andExpect(status().isUnauthorized());
    }

    @Test
    void 로그아웃은_한_기기만_끊고_다른_기기_세션은_유지() throws Exception {
        UUID userId = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        String phone = refreshTokenService.issue(userId).refreshToken();
        String web = refreshTokenService.issue(userId).refreshToken();

        logout(web).andExpect(status().isNoContent());

        refresh(web).andExpect(status().isUnauthorized());
        refresh(phone).andExpect(status().isOk());
    }

    @Test
    void 모든_세션_종료하면_어느_기기도_재발급_불가() throws Exception {
        UUID userId = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        String a = refreshTokenService.issue(userId).refreshToken();
        String b = refreshTokenService.issue(userId).refreshToken();

        refreshTokenService.revokeAll(userId);

        refresh(a).andExpect(status().isUnauthorized());
        refresh(b).andExpect(status().isUnauthorized());
    }

    @Test
    void 세션_없는_예전_토큰은_한_번_받아_주고_새_세션으로_옮긴다() throws Exception {
        UUID userId = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        String migrated = json(refresh(tokenProvider.generateRefreshToken(userId)).andExpect(status().isOk()))
            .get("refreshToken").asText();

        assertThat(tokenProvider.parseRefresh(migrated).sessionId()).isNotNull();
        logout(migrated).andExpect(status().isNoContent());
        refresh(migrated).andExpect(status().isUnauthorized());
    }

    @Test
    void 남의_세션_id_를_넣은_토큰은_거부() throws Exception {
        UUID victim = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        UUID other = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        UUID victimSession = tokenProvider.parseRefresh(refreshTokenService.issue(victim).refreshToken()).sessionId();

        refresh(tokenProvider.generateRefreshToken(other, victimSession)).andExpect(status().isUnauthorized());
    }

    @Test
    void 잘못된_토큰으로_로그아웃해도_204() throws Exception {
        logout("garbage").andExpect(status().isNoContent());
    }

    private JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private ResultActions logout(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON)
            .content("{\"refreshToken\":\"" + token + "\"}"));
    }

    private ResultActions refresh(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
            .content("{\"refreshToken\":\"" + token + "\"}"));
    }
}
