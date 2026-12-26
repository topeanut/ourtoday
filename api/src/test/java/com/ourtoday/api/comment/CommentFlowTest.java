package com.ourtoday.api.comment;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CommentFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserService userService;
    @Autowired CoupleService coupleService;
    @Autowired JwtTokenProvider tokenProvider;
    @Autowired CommentRepository commentRepository;

    String me;
    String partner;
    String stranger;
    String postId;
    String otherPostId;

    @BeforeEach
    void setUp() throws Exception {
        UUID a = newUser("민지");
        UUID b = newUser("지호");
        coupleService.join(b, coupleService.createInvite(a).inviteCode());
        UUID c = newUser("남");
        coupleService.join(newUser("남2"), coupleService.createInvite(c).inviteCode());
        me = token(a);
        partner = token(b);
        stranger = token(c);

        String body = objectMapper.writeValueAsString(Map.of(
            "content", "댓글 테스트", "postedDate", LocalDate.now(ZoneId.of("Asia/Seoul")).toString()));
        postId = objectMapper.readTree(mvc.perform(post("/api/v1/posts").header("Authorization", me)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andReturn().getResponse().getContentAsString()).get("id").asText();
        otherPostId = objectMapper.readTree(mvc.perform(post("/api/v1/posts").header("Authorization", me)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    @Test
    void 상대가_댓글을_달면_오래된_순으로_조회된다() throws Exception {
        write(partner, "좋았어").andExpect(status().isCreated());
        write(me, "또 가자").andExpect(status().isCreated());

        mvc.perform(get(url()).header("Authorization", me))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].content").value("좋았어"))
            .andExpect(jsonPath("$[0].author.nickname").value("지호"))
            .andExpect(jsonPath("$[1].content").value("또 가자"));
    }

    @Test
    void 다른_커플은_조회도_작성도_못한다() throws Exception {
        mvc.perform(get(url()).header("Authorization", stranger))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        write(stranger, "안녕").andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @Test
    void 내_댓글만_수정_삭제할_수_있다() throws Exception {
        String id = commentId(write(partner, "좋았어"));

        edit(me, url() + "/" + id, "고침").andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        mvc.perform(delete(url() + "/" + id).header("Authorization", me))
            .andExpect(status().isForbidden());

        edit(partner, url() + "/" + id, "고침").andExpect(status().isOk())
            .andExpect(jsonPath("$.content").value("고침"));
        mvc.perform(delete(url() + "/" + id).header("Authorization", partner))
            .andExpect(status().isNoContent());
        mvc.perform(get(url()).header("Authorization", me))
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void 다른_게시글_경로로는_댓글을_수정할_수_없다() throws Exception {
        String id = commentId(write(partner, "좋았어"));

        edit(partner, "/api/v1/posts/" + otherPostId + "/comments/" + id, "고침")
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }

    @Test
    void 빈_댓글과_200자_초과는_거절된다() throws Exception {
        write(me, "  ").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        write(me, "가".repeat(201)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        write(me, "가".repeat(200)).andExpect(status().isCreated());
    }

    @Test
    void 피드에_최근_댓글_2개와_개수가_나온다() throws Exception {
        write(me, "1").andExpect(status().isCreated());
        write(partner, "2").andExpect(status().isCreated());
        write(me, "3").andExpect(status().isCreated());

        var content = objectMapper.readTree(mvc.perform(get("/api/v1/posts").header("Authorization", me))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("content");
        for (var p : content) {
            if (!p.get("id").asText().equals(postId)) continue;
            org.assertj.core.api.Assertions.assertThat(p.get("commentCount").asInt()).isEqualTo(3);
            var recent = p.get("recentComments");
            org.assertj.core.api.Assertions.assertThat(recent).hasSize(2);
            org.assertj.core.api.Assertions.assertThat(recent.get(0).get("content").asText()).isEqualTo("2");
            org.assertj.core.api.Assertions.assertThat(recent.get(0).get("author").get("nickname").asText()).isEqualTo("지호");
            org.assertj.core.api.Assertions.assertThat(recent.get(1).get("content").asText()).isEqualTo("3");
            return;
        }
        org.junit.jupiter.api.Assertions.fail("피드에 글이 없음");
    }

    @Test
    void 피드는_삭제_자리를_세지도_보여주지도_않는다() throws Exception {
        String a = commentId(write(me, "원댓글"));
        reply(partner, a, "답글").andExpect(status().isCreated());
        mvc.perform(delete(url() + "/" + a).header("Authorization", me))
            .andExpect(status().isNoContent());

        var content = objectMapper.readTree(mvc.perform(get("/api/v1/posts").header("Authorization", me))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("content");
        for (var p : content) {
            if (!p.get("id").asText().equals(postId)) continue;
            org.assertj.core.api.Assertions.assertThat(p.get("commentCount").asInt()).isEqualTo(1);
            var recent = p.get("recentComments");
            org.assertj.core.api.Assertions.assertThat(recent).hasSize(1);
            org.assertj.core.api.Assertions.assertThat(recent.get(0).get("parentId").asText()).isEqualTo(a);
            return;
        }
        org.junit.jupiter.api.Assertions.fail("피드에 글이 없음");
    }

    @Test
    void 댓글이_없으면_빈_목록과_0() throws Exception {
        mvc.perform(get("/api/v1/posts/" + postId).header("Authorization", me))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.commentCount").value(0))
            .andExpect(jsonPath("$.recentComments.length()").value(0));
    }

    @Test
    void 게시글을_지우면_댓글도_지워진다() throws Exception {
        write(partner, "좋았어").andExpect(status().isCreated());

        mvc.perform(delete("/api/v1/posts/" + postId).header("Authorization", me))
            .andExpect(status().isNoContent());

        org.assertj.core.api.Assertions.assertThat(commentRepository.count()).isZero();
    }

    @Test
    void 탈퇴하면_상대_글에_단_내_댓글도_지워진다() throws Exception {
        write(partner, "좋았어").andExpect(status().isCreated());
        write(me, "나도").andExpect(status().isCreated());

        mvc.perform(delete("/api/v1/users/me").header("Authorization", partner))
            .andExpect(status().isNoContent());

        org.assertj.core.api.Assertions.assertThat(commentRepository.count()).isEqualTo(1);
    }

    @Test
    void 답글을_달면_parentId_가_붙는다() throws Exception {
        String a = commentId(write(partner, "좋았어"));
        reply(me, a, "고마워").andExpect(status().isCreated());

        mvc.perform(get(url()).header("Authorization", me))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].parentId").isEmpty())
            .andExpect(jsonPath("$[1].parentId").value(a))
            .andExpect(jsonPath("$[1].deleted").value(false));
    }

    @Test
    void 답글에_답글을_달면_같은_최상위로_붙는다() throws Exception {
        String a = commentId(write(partner, "좋았어"));
        String r = commentId(reply(me, a, "고마워"));
        String rr = commentId(reply(partner, r, "또 가자"));

        org.assertj.core.api.Assertions.assertThat(
            commentRepository.findById(UUID.fromString(rr)).orElseThrow().getParentId())
            .isEqualTo(UUID.fromString(a));
    }

    @Test
    void 다른_기록의_댓글을_부모로_하면_404() throws Exception {
        String other = commentId(mvc.perform(post("/api/v1/posts/" + otherPostId + "/comments")
            .header("Authorization", partner)
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("content", "다른 글")))));

        reply(me, other, "답글").andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }

    @Test
    void 답글_있는_댓글을_지우면_자리가_남는다() throws Exception {
        String a = commentId(write(me, "원댓글"));
        reply(partner, a, "답글").andExpect(status().isCreated());

        mvc.perform(delete(url() + "/" + a).header("Authorization", me))
            .andExpect(status().isNoContent());

        mvc.perform(get(url()).header("Authorization", me))
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].deleted").value(true))
            .andExpect(jsonPath("$[0].content").value(""))
            .andExpect(jsonPath("$[1].content").value("답글"));
    }

    @Test
    void 답글_없는_댓글은_완전히_지워진다() throws Exception {
        String a = commentId(write(me, "원댓글"));

        mvc.perform(delete(url() + "/" + a).header("Authorization", me))
            .andExpect(status().isNoContent());

        mvc.perform(get(url()).header("Authorization", me))
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void 삭제_자리의_마지막_답글을_지우면_자리도_사라진다() throws Exception {
        String a = commentId(write(me, "원댓글"));
        String r = commentId(reply(partner, a, "답글"));
        mvc.perform(delete(url() + "/" + a).header("Authorization", me))
            .andExpect(status().isNoContent());

        mvc.perform(delete(url() + "/" + r).header("Authorization", partner))
            .andExpect(status().isNoContent());

        mvc.perform(get(url()).header("Authorization", me))
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void 삭제_자리는_수정할_수_없다() throws Exception {
        String a = commentId(write(me, "원댓글"));
        reply(partner, a, "답글").andExpect(status().isCreated());
        mvc.perform(delete(url() + "/" + a).header("Authorization", me))
            .andExpect(status().isNoContent());

        edit(me, url() + "/" + a, "고침").andExpect(status().isNotFound());
    }

    @Test
    void 삭제_자리는_다시_지워도_204() throws Exception {
        String a = commentId(write(me, "원댓글"));
        reply(partner, a, "답글").andExpect(status().isCreated());
        mvc.perform(delete(url() + "/" + a).header("Authorization", me))
            .andExpect(status().isNoContent());

        mvc.perform(delete(url() + "/" + a).header("Authorization", me))
            .andExpect(status().isNoContent());

        mvc.perform(get(url()).header("Authorization", me))
            .andExpect(jsonPath("$.length()").value(2));
    }

    private String url() {
        return "/api/v1/posts/" + postId + "/comments";
    }

    private ResultActions write(String token, String content) throws Exception {
        return mvc.perform(post(url()).header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("content", content))));
    }

    private ResultActions reply(String token, String parentId, String content) throws Exception {
        return mvc.perform(post(url()).header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("content", content, "parentId", parentId))));
    }

    private ResultActions edit(String token, String path, String content) throws Exception {
        return mvc.perform(patch(path).header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("content", content))));
    }

    private String commentId(ResultActions created) throws Exception {
        return objectMapper.readTree(created.andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private UUID newUser(String nickname) {
        UUID id = userService.findOrCreateByKakaoId("kakao-" + UUID.randomUUID()).getId();
        userService.updateMe(id, new UserUpdateRequest(nickname, null));
        return id;
    }

    private String token(UUID userId) {
        return "Bearer " + tokenProvider.generateAccessToken(userId);
    }
}
