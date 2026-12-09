package com.concert.ticketing.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.concert.ticketing.support.IntegrationTestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
class AuthApiIT extends IntegrationTestSupport {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;

    @Test
    void 가입_로그인_후_리프레시_토큰은_한_번만_쓸_수_있고_재사용하면_계열_전체가_폐기된다() throws Exception {
        String email = "rotation@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"password123","name":"tester"}""".formatted(email)))
                .andExpect(status().isCreated());

        JsonNode login = json(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"password123"}""".formatted(email)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String oldRefresh = login.get("refreshToken").asText();

        JsonNode rotated = json(mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + oldRefresh + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String newRefresh = rotated.get("refreshToken").asText();

        // 이미 교체된 옛 토큰 재사용 → 탈취 의심 → 거절 + 새 토큰까지 폐기
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + oldRefresh + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REUSE_DETECTED"));

        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + newRefresh + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 로그아웃한_액세스_토큰은_더_이상_쓸_수_없다() throws Exception {
        String email = "logout@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"password123","name":"tester"}""".formatted(email)));
        JsonNode login = json(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"password123"}""".formatted(email)))
                .andReturn().getResponse().getContentAsString());
        String bearer = "Bearer " + login.get("accessToken").asText();

        mvc.perform(get("/api/reservations/me").header("Authorization", bearer)).andExpect(status().isOk());

        mvc.perform(post("/api/auth/logout").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + login.get("refreshToken").asText() + "\"}"))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/reservations/me").header("Authorization", bearer))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 토큰_없이_보호된_API_를_부르면_401() throws Exception {
        mvc.perform(get("/api/reservations/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void 공연_조회는_로그인_없이_가능하다() throws Exception {
        mvc.perform(get("/api/concerts/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("CS Live Tour 2027"));
    }

    private JsonNode json(String body) throws Exception {
        return objectMapper.readTree(body);
    }
}
