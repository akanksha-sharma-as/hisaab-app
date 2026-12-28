package com.hisaab.auth;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Full-page Google sign-in, used by the iPhone home-screen app. */
@SpringBootTest
@AutoConfigureMockMvc
class GoogleRedirectTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private GoogleTokenVerifier verifier;

    @BeforeEach
    void cleanDatabase() {
        jdbc.update("DELETE FROM expense_splits");
        jdbc.update("DELETE FROM expenses");
        jdbc.update("DELETE FROM group_members");
        jdbc.update("DELETE FROM expense_groups");
        jdbc.update("DELETE FROM users");
    }

    private ResultActions handoff(String code) throws Exception {
        return mvc.perform(post("/api/auth/google/handoff").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\"}"));
    }

    private String codeFrom(MvcResult r) {
        String loc = r.getResponse().getHeader("Location");
        assertThat(loc).startsWith("/#gdone-");
        return loc.substring("/#gdone-".length());
    }

    @Test
    void matchingNonceSignsInOnceThroughTheHandoffCode() throws Exception {
        when(verifier.verify("tok-n")).thenReturn(new GoogleTokenVerifier.GoogleUser("g-9", "neha@gmail.com", "Neha", "abc123"));
        MvcResult r = mvc.perform(post("/api/auth/google/redirect")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("credential", "tok-n").param("g_csrf_token", "x")
                        .cookie(new Cookie("cb_gnonce", "abc123")))
                .andExpect(status().isSeeOther()).andReturn();
        String code = codeFrom(r);
        handoff(code).andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value("neha@gmail.com"));
        // A code works only once.
        handoff(code).andExpect(status().isUnauthorized());
    }

    @Test
    void googlesOwnCsrfCookieAlsoWorks() throws Exception {
        when(verifier.verify("tok-c")).thenReturn(new GoogleTokenVerifier.GoogleUser("g-8", "om@gmail.com", "Om"));
        MvcResult r = mvc.perform(post("/api/auth/google/redirect")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("credential", "tok-c").param("g_csrf_token", "same")
                        .cookie(new Cookie("g_csrf_token", "same")))
                .andExpect(status().isSeeOther()).andReturn();
        handoff(codeFrom(r)).andExpect(status().isOk());
    }

    @Test
    void sign_inNotStartedFromContriBoxIsRefused() throws Exception {
        when(verifier.verify("tok-x")).thenReturn(new GoogleTokenVerifier.GoogleUser("g-7", "x@gmail.com", "X", "real"));
        mvc.perform(post("/api/auth/google/redirect")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("credential", "tok-x").param("g_csrf_token", "a")
                        .cookie(new Cookie("cb_gnonce", "other"), new Cookie("g_csrf_token", "b")))
                .andExpect(status().isSeeOther())
                .andExpect(header().string("Location", "/#gfail"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isZero();
    }

    @Test
    void missingOrBadTokenGoesBackWithAFailureNote() throws Exception {
        mvc.perform(post("/api/auth/google/redirect").contentType(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(status().isSeeOther())
                .andExpect(header().string("Location", "/#gfail"));
        handoff("made-up").andExpect(status().isUnauthorized());
    }
}
