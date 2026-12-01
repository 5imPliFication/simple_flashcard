package com.simpleflashcard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import com.jayway.jsonpath.JsonPath;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.simpleflashcard.service.UserService;

/** Personal access tokens and the MCP endpoint. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class McpIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    MongoTemplate mongo;
    @Autowired
    UserService users;

    @BeforeEach
    void clean() {
        for (String c : List.of("users", "decks", "deckProgress", "studyDays", "apiTokens")) {
            mongo.getCollection(c).deleteMany(new Document());
        }
    }

    private String tokenFor(String sub, String handle) throws Exception {
        users.setHandle(users.recordLogin(sub, sub + "@example.com", "User " + sub, null), handle);
        String body = mvc.perform(post("/api/me/tokens").with(oidcLogin().idToken(t -> t.subject(sub))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"test\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private ResultActions rpc(String token, String method, String params) throws Exception {
        return mvc.perform(post("/mcp").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                .content("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"%s\", \"params\": %s}".formatted(method, params)));
    }

    /** Calls a tool and returns its text result (JSON for successful calls). */
    private String call(String token, String tool, String args) throws Exception {
        String body = rpc(token, "tools/call", "{\"name\": \"%s\", \"arguments\": %s}".formatted(tool, args))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.result.content[0].text");
    }

    @Test
    void rejectsMissingOrBadTokens() throws Exception {
        mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"tools/list\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("WWW-Authenticate"));
        rpc("sfc_nope", "tools/list", "{}").andExpect(status().isUnauthorized());
    }

    @Test
    void handshakeAndToolList() throws Exception {
        String token = tokenFor("a", "alice");
        rpc(token, "initialize", """
                {"protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "t", "version": "1"}}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.protocolVersion").value("2025-06-18"))
                .andExpect(jsonPath("$.result.capabilities.tools").exists());
        mvc.perform(post("/mcp").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\": \"2.0\", \"method\": \"notifications/initialized\"}"))
                .andExpect(status().isAccepted());
        rpc(token, "tools/list", "{}")
                .andExpect(jsonPath("$.result.tools[*].name").value(hasItems("create_deck", "get_deck", "record_answers")));
        rpc(token, "nope", "{}").andExpect(jsonPath("$.error.code").value(-32601));
    }

    @Test
    void decksAndStudyThroughTools() throws Exception {
        String token = tokenFor("a", "alice");
        String created = call(token, "create_deck", """
                {"title": "Capitals", "tags": ["geo"], "cards": [{"term": "France", "definition": "Paris"}]}""");
        String deckId = JsonPath.read(created, "$.id");

        String added = call(token, "add_cards", """
                {"deckId": "%s", "cards": [{"term": "Japan", "definition": "Tokyo"}]}""".formatted(deckId));
        assertThat((Integer) JsonPath.read(added, "$.cardCount")).isEqualTo(2);
        String cardId = JsonPath.read(added, "$.cards[0].id");

        String updated = call(token, "update_deck", "{\"deckId\": \"%s\", \"title\": \"World capitals\"}".formatted(deckId));
        assertThat((String) JsonPath.read(updated, "$.title")).isEqualTo("World capitals");
        assertThat((Integer) JsonPath.read(updated, "$.cardCount")).isEqualTo(2);

        call(token, "record_answers", """
                {"deckId": "%s", "answers": [{"cardId": "%s", "correct": false}]}""".formatted(deckId, cardId));
        String progress = call(token, "get_card_progress", "{\"deckId\": \"%s\"}".formatted(deckId));
        assertThat((String) JsonPath.read(progress, "$.cards[0].state")).isEqualTo("weak");
        assertThat((String) JsonPath.read(progress, "$.cards[1].state")).isEqualTo("new");
        assertThat((Integer) JsonPath.read(call(token, "get_study_stats", "{}"), "$.today")).isEqualTo(1);

        String mine = call(token, "list_my_decks", "{\"query\": \"capitals\"}");
        assertThat((Integer) JsonPath.read(mine, "$.totalItems")).isEqualTo(1);
    }

    @Test
    void toolErrorsAndOwnership() throws Exception {
        String alice = tokenFor("a", "alice");
        String bob = tokenFor("b", "bob");
        String deckId = JsonPath.read(call(alice, "create_deck",
                "{\"title\": \"Private\", \"cards\": [{\"term\": \"x\", \"definition\": \"y\"}]}"), "$.id");

        rpc(bob, "tools/call", "{\"name\": \"delete_deck\", \"arguments\": {\"deckId\": \"%s\"}}".formatted(deckId))
                .andExpect(jsonPath("$.result.isError").value(true));
        rpc(alice, "tools/call", "{\"name\": \"create_deck\", \"arguments\": {\"title\": \"\", \"cards\": []}}")
                .andExpect(jsonPath("$.result.isError").value(true));
        rpc(alice, "tools/call", "{\"name\": \"create_deck\", \"arguments\": {\"title\": 5, \"cards\": \"no\"}}")
                .andExpect(jsonPath("$.result.isError").value(true));
        assertThat(mongo.getCollection("decks").countDocuments()).isEqualTo(1);
    }

    @Test
    void revokedTokenStopsWorking() throws Exception {
        String token = tokenFor("a", "alice");
        String list = mvc.perform(get("/api/me/tokens").with(oidcLogin().idToken(t -> t.subject("a"))))
                .andExpect(jsonPath("$[0].prefix").value(token.substring(0, 10)))
                .andExpect(jsonPath("$[0].tokenHash").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(list, "$[0].id");
        mvc.perform(delete("/api/me/tokens/" + id).with(oidcLogin().idToken(t -> t.subject("a"))).with(csrf()))
                .andExpect(status().isNoContent());
        rpc(token, "tools/list", "{}").andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsForeignBrowserOrigins() throws Exception {
        String token = tokenFor("a", "alice");
        mvc.perform(post("/mcp").header("Authorization", "Bearer " + token).header("Origin", "https://evil.example")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\": \"2.0\", \"id\": 1, \"method\": \"tools/list\"}"))
                .andExpect(status().isForbidden());
    }
}
