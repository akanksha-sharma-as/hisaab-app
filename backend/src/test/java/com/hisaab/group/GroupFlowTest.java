package com.hisaab.group;

import com.fasterxml.jackson.databind.JsonNode;
import com.hisaab.auth.GoogleTokenVerifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class GroupFlowTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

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

    @Test
    void apiNeedsLogin() throws Exception {
        mvc.perform(get("/api/groups")).andExpect(status().isUnauthorized());
        // The web app tells real answers from Render's "waking up" page by this mark.
        mvc.perform(get("/api/status")).andExpect(status().isOk()).andExpect(header().string("X-ContriBox", "1"));
        mvc.perform(get("/index.html")).andExpect(header().string("X-ContriBox", "1"));
    }

    @Test
    void registerLoginAndWrongPassword() throws Exception {
        register("Akanksha", "Ak@Example.com");
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"X\",\"email\":\"ak@example.com\",\"password\":\"password123\"}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\" AK@example.com \",\"password\":\"password123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.name").value("Akanksha"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ak@example.com\",\"password\":\"wrong-pass\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void friendsShareAGroupAndSettleUp() throws Exception {
        String ak = register("Akanksha", "ak@example.com");
        String rahul = googleLogin("g-rahul", "rahul@example.com", "Rahul K");
        String stranger = register("Stranger", "s@example.com");

        // Akanksha makes a group, then adds Rahul and Priya by email.
        JsonNode group = body(call(ak, post("/api/groups"), "{\"name\":\"Goa trip\",\"currency\":\"inr\"}")
                .andExpect(status().isCreated()));
        long groupId = group.get("id").asLong();
        assertThat(group.get("members")).hasSize(1);
        assertThat(group.get("currency").asText()).isEqualTo("INR");
        long akId = group.get("myMemberId").asLong();
        call(ak, post("/api/groups/" + groupId + "/members"), "{\"name\":\"Rahul\",\"email\":\"rahul@example.com\"}")
                .andExpect(status().isOk());
        group = body(call(ak, post("/api/groups/" + groupId + "/members"),
                "{\"name\":\"Priya\",\"email\":\"priya@example.com\"}").andExpect(status().isOk()));
        assertThat(group.get("members")).hasSize(3);
        long rahulSpot = group.get("members").get(1).get("id").asLong();
        long priyaId = group.get("members").get(2).get("id").asLong();

        // Strangers can't see it.
        call(stranger, get("/api/groups/" + groupId), null).andExpect(status().isNotFound());

        // Rahul signs in with Google using that email, so the spot is already his.
        JsonNode joined = body(call(rahul, get("/api/groups/" + groupId), null).andExpect(status().isOk()));
        assertThat(joined.get("myMemberId").asLong()).isEqualTo(rahulSpot);

        // Akanksha pays 300 for all three.
        call(ak, post("/api/groups/" + groupId + "/expenses"),
                "{\"kind\":\"EXPENSE\",\"description\":\"Dinner\",\"amountPaise\":30000,\"paidBy\":" + akId
                        + ",\"splitMode\":\"EQUAL\",\"memberIds\":[" + akId + "," + rahulSpot + "," + priyaId + "]}")
                .andExpect(status().isOk());

        // Rahul pays 100 for a cab, exact split: he owes 40, Akanksha 60.
        JsonNode afterCab = body(call(rahul, post("/api/groups/" + groupId + "/expenses"),
                "{\"kind\":\"EXPENSE\",\"description\":\"Cab\",\"amountPaise\":10000,\"paidBy\":" + rahulSpot
                        + ",\"splitMode\":\"EXACT\",\"shares\":{\"" + rahulSpot + "\":4000,\"" + akId + "\":6000}}")
                .andExpect(status().isOk()));
        // Akanksha: +300 -100 -60 = +140; Rahul: +100 -100 -40 = -40; Priya: -100
        assertThat(afterCab.get("balances").get(String.valueOf(akId)).asLong()).isEqualTo(14000);
        assertThat(afterCab.get("balances").get(String.valueOf(rahulSpot)).asLong()).isEqualTo(-4000);
        assertThat(afterCab.get("balances").get(String.valueOf(priyaId)).asLong()).isEqualTo(-10000);
        assertThat(afterCab.get("settlements")).hasSize(2);
        assertThat(afterCab.get("totalSpentPaise").asLong()).isEqualTo(40000);

        // Shares that don't add up are refused.
        call(ak, post("/api/groups/" + groupId + "/expenses"),
                "{\"kind\":\"EXPENSE\",\"description\":\"Bad\",\"amountPaise\":1000,\"paidBy\":" + akId
                        + ",\"splitMode\":\"EXACT\",\"shares\":{\"" + akId + "\":500}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SHARES_MISMATCH"));

        // Rahul pays Akanksha back 40.
        JsonNode afterPay = body(call(rahul, post("/api/groups/" + groupId + "/expenses"),
                "{\"kind\":\"PAYMENT\",\"amountPaise\":4000,\"paidBy\":" + rahulSpot + ",\"toMemberId\":" + akId + "}")
                .andExpect(status().isOk()));
        assertThat(afterPay.get("balances").get(String.valueOf(rahulSpot)).asLong()).isZero();
        assertThat(afterPay.get("settlements")).hasSize(1);

        // Edit the dinner to 600, then delete the cab.
        long dinnerId = findExpense(afterPay, "Dinner");
        long cabId = findExpense(afterPay, "Cab");
        call(ak, put("/api/groups/" + groupId + "/expenses/" + dinnerId),
                "{\"kind\":\"EXPENSE\",\"description\":\"Dinner\",\"amountPaise\":60000,\"paidBy\":" + akId
                        + ",\"splitMode\":\"EQUAL\",\"memberIds\":[" + akId + "," + rahulSpot + "," + priyaId + "]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSpentPaise").value(70000));
        call(ak, delete("/api/groups/" + groupId + "/expenses/" + cabId), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSpentPaise").value(60000));

        // Priya is in an expense, so she can't be removed. Only the creator can delete the group.
        call(ak, delete("/api/groups/" + groupId + "/members/" + priyaId), null)
                .andExpect(status().isBadRequest());
        call(rahul, delete("/api/groups/" + groupId), null).andExpect(status().isForbidden());
        call(ak, get("/api/groups"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Goa trip"))
                .andExpect(jsonPath("$[0].memberCount").value(3));
        call(ak, delete("/api/groups/" + groupId), null).andExpect(status().isNoContent());
        call(rahul, get("/api/groups"), null).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void joiningWithoutPickingANameAddsYou() throws Exception {
        String ak = register("Akanksha", "ak@example.com");
        String other = register("Akanksha", "ak2@example.com");
        JsonNode group = body(call(ak, post("/api/groups"), "{\"name\":\"Flat\"}").andExpect(status().isCreated()));
        JsonNode joined = body(call(other, post("/api/invites/" + group.get("inviteCode").asText() + "/join"), "{}")
                .andExpect(status().isOk()));
        assertThat(joined.get("members")).hasSize(2);
        assertThat(joined.get("members").get(1).get("name").asText()).isEqualTo("Akanksha 2");
    }

    @Test
    void addingByEmailLinksExistingAndFutureAccounts() throws Exception {
        String ak = register("Akanksha", "ak@example.com");
        String rahul = googleLogin("g-rahul", "rahul@example.com", "Rahul");
        JsonNode group = body(call(ak, post("/api/groups"), "{\"name\":\"Flat\"}").andExpect(status().isCreated()));
        long groupId = group.get("id").asLong();
        String code = group.get("inviteCode").asText();

        // Adding a friend needs their phone number or email.
        call(ak, post("/api/groups/" + groupId + "/members"), "{\"name\":\"Nobody\"}")
                .andExpect(jsonPath("$.code").value("CONTACT_REQUIRED"));
        call(ak, post("/api/groups/" + groupId + "/members"), "{\"name\":\"Nobody\",\"email\":\" \"}")
                .andExpect(status().isBadRequest());

        // Rahul already signs in with Google: adding his email puts the group on his home screen at once.
        call(ak, post("/api/groups/" + groupId + "/members"),
                "{\"name\":\"Rahul\",\"email\":\" Rahul@Example.com \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[1].joined").value(true));
        call(rahul, get("/api/groups"), null).andExpect(jsonPath("$[0].name").value("Flat"));

        // Priya has no account yet; her spot waits for her email. Her phone is kept for the WhatsApp invite.
        call(ak, post("/api/groups/" + groupId + "/members"),
                "{\"name\":\"Priya\",\"email\":\"priya@example.com\",\"phone\":\"98765 43210\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[2].joined").value(false))
                .andExpect(jsonPath("$.members[2].invitedEmail").value("priya@example.com"))
                .andExpect(jsonPath("$.members[2].phone").value("919876543210"));
        call(ak, post("/api/groups/" + groupId + "/members"), "{\"name\":\"P2\",\"email\":\"priya@example.com\"}")
                .andExpect(jsonPath("$.code").value("EMAIL_IN_GROUP"));
        call(ak, post("/api/groups/" + groupId + "/members"),
                        "{\"name\":\"P3\",\"email\":\"p3@example.com\",\"phone\":\"123\"}")
                .andExpect(jsonPath("$.code").value("BAD_PHONE"));

        // Someone else can't take Priya's reserved spot through the invite link.
        String stranger = register("Stranger", "s@example.com");
        call(stranger, get("/api/invites/" + code), null).andExpect(jsonPath("$.openSpots.length()").value(0));
        JsonNode now = body(call(ak, get("/api/groups/" + groupId), null));
        long priyaSpot = now.get("members").get(2).get("id").asLong();
        call(stranger, post("/api/invites/" + code + "/join"), "{\"memberId\":" + priyaSpot + "}")
                .andExpect(jsonPath("$.code").value("SPOT_TAKEN"));

        // Making a password account with Priya's email doesn't prove it's her, so it doesn't get her spot.
        String fake = register("Not Priya", "priya@example.com");
        call(fake, get("/api/groups/" + groupId), null).andExpect(status().isNotFound());
        call(fake, get("/api/invites/" + code), null).andExpect(jsonPath("$.openSpots.length()").value(0));
        call(fake, post("/api/invites/" + code + "/join"), "{\"memberId\":" + priyaSpot + "}")
                .andExpect(jsonPath("$.code").value("SPOT_TAKEN"));

        // When Priya signs in with Google using that email, the group is already hers.
        String priya = googleLogin("g-priya", "priya@example.com", "Priya S");
        JsonNode mine = body(call(priya, get("/api/groups/" + groupId), null).andExpect(status().isOk()));
        assertThat(mine.get("myMemberId").asLong()).isEqualTo(priyaSpot);
    }

    @Test
    void aPhoneOnlyFriendJoinsThroughTheirPrivateLinkOnce() throws Exception {
        String ak = register("Akanksha", "ak@example.com");
        JsonNode group = body(call(ak, post("/api/groups"), "{\"name\":\"Goa\"}").andExpect(status().isCreated()));
        long groupId = group.get("id").asLong();
        JsonNode added = body(call(ak, post("/api/groups/" + groupId + "/members"),
                "{\"name\":\"Rahul\",\"phone\":\"98765 43210\"}").andExpect(status().isOk()));
        JsonNode spot = added.get("members").get(1);
        assertThat(spot.get("phone").asText()).isEqualTo("919876543210");
        assertThat(spot.get("invitedEmail").isNull()).isTrue();
        String link = spot.get("claimCode").asText();
        assertThat(link).hasSize(24);

        // Rahul opens his private link (signed in any way) and becomes "Rahul".
        String rahul = register("Rahul K", "rahul@example.com");
        call(rahul, get("/api/claims/" + link), null)
                .andExpect(jsonPath("$.groupName").value("Goa"))
                .andExpect(jsonPath("$.memberName").value("Rahul"))
                .andExpect(jsonPath("$.available").value(true));
        JsonNode joined = body(call(rahul, post("/api/claims/" + link), null).andExpect(status().isOk()));
        assertThat(joined.get("myMemberId").asLong()).isEqualTo(spot.get("id").asLong());

        // Akanksha sees which account joined as Rahul. The link is gone.
        JsonNode now = body(call(ak, get("/api/groups/" + groupId), null));
        assertThat(now.get("members").get(1).get("accountEmail").asText()).isEqualTo("rahul@example.com");
        assertThat(now.get("members").get(1).get("claimCode").isNull()).isTrue();

        // The link works once.
        String other = register("Other", "o@example.com");
        call(other, get("/api/claims/" + link), null).andExpect(jsonPath("$.available").value(false));
        call(other, post("/api/claims/" + link), null).andExpect(jsonPath("$.code").value("LINK_USED"));
        call(other, get("/api/groups/" + groupId), null).andExpect(status().isNotFound());

        // Someone already in the group can't take a second spot.
        JsonNode withPriya = body(call(ak, post("/api/groups/" + groupId + "/members"),
                "{\"name\":\"Priya\",\"email\":\"priya@example.com\"}"));
        String priyaLink = withPriya.get("members").get(2).get("claimCode").asText();
        call(rahul, post("/api/claims/" + priyaLink), null).andExpect(jsonPath("$.code").value("ALREADY_IN_GROUP"));
    }

    @Test
    void anOldNameOnlySpotCanBeGivenAnEmailButNotPickedFromTheInvite() throws Exception {
        String ak = register("Akanksha", "ak@example.com");
        JsonNode group = body(call(ak, post("/api/groups"), "{\"name\":\"Flat\"}").andExpect(status().isCreated()));
        long groupId = group.get("id").asLong();
        String code = group.get("inviteCode").asText();
        // A spot from before emails were required: just a name.
        jdbc.update("INSERT INTO group_members (group_id, display_name, created_at) VALUES (?, 'Neha', NOW())", groupId);
        JsonNode withNeha = body(call(ak, get("/api/groups/" + groupId), null));
        long nehaSpot = withNeha.get("members").get(1).get("id").asLong();
        // It gets a private link too, so it can be sent on WhatsApp.
        assertThat(withNeha.get("members").get(1).get("claimCode").asText()).hasSize(24);

        // Nobody can pick it from the invite link.
        String someone = googleLogin("g-x", "x@example.com", "Neha");
        call(someone, get("/api/invites/" + code), null).andExpect(jsonPath("$.openSpots.length()").value(0));
        call(someone, post("/api/invites/" + code + "/join"), "{\"memberId\":" + nehaSpot + "}")
                .andExpect(jsonPath("$.code").value("SPOT_TAKEN"));

        // Akanksha gives it Neha's email; when Neha signs in with Google it's hers.
        call(ak, patch("/api/groups/" + groupId + "/members/" + nehaSpot), "{\"email\":\"neha@example.com\",\"phone\":\"9876543210\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[1].invitedEmail").value("neha@example.com"))
                .andExpect(jsonPath("$.members[1].phone").value("919876543210"));
        String neha = googleLogin("g-neha", "neha@example.com", "Neha R");
        JsonNode mine = body(call(neha, get("/api/groups/" + groupId), null).andExpect(status().isOk()));
        assertThat(mine.get("myMemberId").asLong()).isEqualTo(nehaSpot);

        // A joined spot's email can't be changed.
        call(ak, patch("/api/groups/" + groupId + "/members/" + nehaSpot), "{\"email\":\"other@example.com\"}")
                .andExpect(jsonPath("$.code").value("MEMBER_JOINED"));
    }

    private long findExpense(JsonNode group, String description) {
        for (JsonNode e : group.get("expenses")) {
            if (e.get("description").asText().equals(description)) {
                return e.get("id").asLong();
            }
        }
        throw new AssertionError("No expense " + description);
    }

    private String register(String name, String email) throws Exception {
        String response = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"email\":\"" + email + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("accessToken").asText();
    }

    private String googleLogin(String sub, String email, String name) throws Exception {
        String credential = "tok-" + sub;
        when(verifier.verify(credential)).thenReturn(new GoogleTokenVerifier.GoogleUser(sub, email, name));
        String response = mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credential\":\"" + credential + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("accessToken").asText();
    }

    private ResultActions call(String token, MockHttpServletRequestBuilder request, String content) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (content != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(content);
        }
        return mvc.perform(request);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
