package com.ourtoday.api.location;

import com.ourtoday.api.auth.JwtTokenProvider;
import com.ourtoday.api.couple.CoupleService;
import com.ourtoday.api.user.UserService;
import com.ourtoday.api.user.dto.UserUpdateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 위치 공유 스위치가 꺼지면(출시 전) 위치 API 는 전부 없는 것처럼 404 */
@SpringBootTest(properties = "app.location.sharing-enabled=false")
@AutoConfigureMockMvc
@Transactional
class LocationFeatureDisabledTest {

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired CoupleService coupleService;
    @Autowired JwtTokenProvider tokenProvider;

    String me;

    @BeforeEach
    void setUp() {
        UUID meId = newUser("민지");
        UUID partnerId = newUser("지호");
        coupleService.join(partnerId, coupleService.createInvite(meId).inviteCode());
        me = "Bearer " + tokenProvider.generateAccessToken(meId);
    }

    @Test
    void 모든_위치_API가_404() throws Exception {
        mvc.perform(get("/api/v1/location/sharing").header("Authorization", me)).andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/location/sharing").header("Authorization", me)
            .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/location/partner").header("Authorization", me)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/location/track").param("date", "2026-11-20").header("Authorization", me))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/location/notices").header("Authorization", me)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/location/my-track").param("date", "2026-11-20").header("Authorization", me))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/location/my-track/dates").param("from", "2026-11-01").param("to", "2026-11-30")
            .header("Authorization", me)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/location/my-track/all").header("Authorization", me)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/location/my-track").param("date", "2026-11-20").header("Authorization", me))
            .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/location/consent").header("Authorization", me)).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/location/precise").header("Authorization", me)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/location/precise").header("Authorization", me)).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/location/points").header("Authorization", me)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"points\":[{\"lat\":37.1,\"lng\":127.1,\"capturedAt\":\"2026-11-20T00:00:00Z\",\"source\":\"COARSE\"}]}"))
            .andExpect(status().isNotFound());
    }

    private UUID newUser(String nickname) {
        UUID id = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        userService.updateMe(id, new UserUpdateRequest(nickname, null));
        return id;
    }
}
