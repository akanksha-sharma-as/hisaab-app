package com.hisaab.auth;

import com.hisaab.common.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class GoogleLoginTest {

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

    private ResultActions google(String credential) throws Exception {
        return mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON)
                .content("{\"credential\":\"" + credential + "\"}"));
    }

    private ResultActions passwordLogin(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    @Test
    void firstGoogleSignInMakesAnAccountAndTheSecondReusesIt() throws Exception {
        when(verifier.verify("tok-1")).thenReturn(new GoogleTokenVerifier.GoogleUser("g-1", "Riya@Gmail.com", "Riya"));
        google("tok-1").andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.name").value("Riya"))
                .andExpect(jsonPath("$.user.email").value("riya@gmail.com"));
        google("tok-1").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(1);
        // A Google-only account has no password, so password login can't get in.
        passwordLogin("riya@gmail.com", "anything1").andExpect(status().isUnauthorized());
    }

    @Test
    void googleTakesOverAnEmailAccountAndItsPasswordStops() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Aman\",\"email\":\"aman@gmail.com\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated());
        when(verifier.verify("tok-2")).thenReturn(new GoogleTokenVerifier.GoogleUser("g-2", "aman@gmail.com", "Aman K"));
        google("tok-2").andExpect(status().isOk()).andExpect(jsonPath("$.user.name").value("Aman"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isEqualTo(1);
        passwordLogin("aman@gmail.com", "password123").andExpect(status().isUnauthorized());
    }

    @Test
    void googleSignInJoinsASpotReservedForThatEmail() throws Exception {
        String owner = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ak\",\"email\":\"ak@gmail.com\",\"password\":\"password123\"}"))
                .andReturn().getResponse().getContentAsString();
        String token = owner.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
        String groupJson = mvc.perform(post("/api/groups").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Goa\",\"currency\":\"INR\"}"))
                .andReturn().getResponse().getContentAsString();
        String groupId = groupJson.replaceAll("^\\{\"id\":(\\d+).*", "$1");
        mvc.perform(post("/api/groups/" + groupId + "/members").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Riya\",\"email\":\"riya@gmail.com\"}"))
                .andExpect(status().is2xxSuccessful());

        when(verifier.verify("tok-3")).thenReturn(new GoogleTokenVerifier.GoogleUser("g-3", "riya@gmail.com", "Riya S"));
        google("tok-3").andExpect(status().isOk());
        Integer linked = jdbc.queryForObject(
                "SELECT COUNT(*) FROM group_members m JOIN users u ON u.id = m.user_id WHERE u.email = 'riya@gmail.com'",
                Integer.class);
        assertThat(linked).isEqualTo(1);
    }

    @Test
    void badTokenIsRefusedAndConfigIsPublic() throws Exception {
        when(verifier.verify("bad")).thenThrow(new ApiException(HttpStatus.UNAUTHORIZED, "GOOGLE_INVALID", "no"));
        google("bad").andExpect(status().isUnauthorized());
        when(verifier.clientId()).thenReturn("client-123");
        mvc.perform(get("/api/auth/config")).andExpect(status().isOk())
                .andExpect(jsonPath("$.googleClientId").value("client-123"));
    }

    @Test
    void realVerifierRefusesWhenNotSetUp() {
        GoogleTokenVerifier off = new GoogleTokenVerifier("");
        assertThat(off.clientId()).isNull();
        assertThatThrownBy(() -> off.verify("x")).isInstanceOf(ApiException.class);
    }
}
