package com.hisaab.group;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
        mvc.perform(get("/api/status")).andExpect(status().isOk());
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
        String rahul = register("Rahul K", "rahul@example.com");
        String stranger = register("Stranger", "s@example.com");

        // Akanksha makes a group with Rahul and Priya as names.
        JsonNode group = body(call(ak, post("/api/groups"),
                "{\"name\":\"Goa trip\",\"currency\":\"inr\",\"members\":[\"Rahul\",\"Priya\",\"rahul\"]}")
                .andExpect(status().isCreated()));
        long groupId = group.get("id").asLong();
        assertThat(group.get("members")).hasSize(3);
        assertThat(group.get("currency").asText()).isEqualTo("INR");
        long akId = group.get("myMemberId").asLong();
        long rahulSpot = group.get("members").get(1).get("id").asLong();
        long priyaId = group.get("members").get(2).get("id").asLong();
        String code = group.get("inviteCode").asText();

        // Strangers can't see it.
        call(stranger, get("/api/groups/" + groupId), null).andExpect(status().isNotFound());

        // Rahul opens the invite and picks the "Rahul" name.
        call(rahul, get("/api/invites/" + code), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Goa trip"))
                .andExpect(jsonPath("$.openSpots.length()").value(2));
        JsonNode joined = body(call(rahul, post("/api/invites/" + code + "/join"), "{\"memberId\":" + rahulSpot + "}")
                .andExpect(status().isOk()));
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
        String rahul = register("Rahul", "rahul@example.com");
        JsonNode group = body(call(ak, post("/api/groups"), "{\"name\":\"Flat\"}").andExpect(status().isCreated()));
        long groupId = group.get("id").asLong();
        String code = group.get("inviteCode").asText();

        // Rahul already has an account: adding his email puts the group on his home screen at once.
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
        call(ak, post("/api/groups/" + groupId + "/members"), "{\"name\":\"P3\",\"phone\":\"123\"}")
                .andExpect(jsonPath("$.code").value("BAD_PHONE"));

        // Someone else can't take Priya's reserved spot through the invite link.
        String stranger = register("Stranger", "s@example.com");
        call(stranger, get("/api/invites/" + code), null).andExpect(jsonPath("$.openSpots.length()").value(0));
        JsonNode now = body(call(ak, get("/api/groups/" + groupId), null));
        long priyaSpot = now.get("members").get(2).get("id").asLong();
        call(stranger, post("/api/invites/" + code + "/join"), "{\"memberId\":" + priyaSpot + "}")
                .andExpect(jsonPath("$.code").value("SPOT_TAKEN"));

        // When Priya signs up with that email, the group is already hers.
        String priya = register("Priya S", "priya@example.com");
        JsonNode mine = body(call(priya, get("/api/groups/" + groupId), null).andExpect(status().isOk()));
        assertThat(mine.get("myMemberId").asLong()).isEqualTo(priyaSpot);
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
