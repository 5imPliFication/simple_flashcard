package com.simpleflashcard;

import com.simpleflashcard.model.Deck;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.simpleflashcard.model.User;
import com.simpleflashcard.service.UserService;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class ApiIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    MongoTemplate mongo;
    @Autowired
    UserService users;

    @BeforeEach
    void clean() {
        for (String c : List.of("users", "decks", "deckProgress", "sessions", "studySessions", "studyDays",
                "likes", "bookmarks", "deckViews", "reports")) {
            mongo.getCollection(c).deleteMany(new Document());
        }
    }

    // ---------- helpers ----------

    private User signedUp(String sub, String handle) {
        User u = users.recordLogin(sub, sub + "@example.com", "User " + sub, null);
        return handle == null ? u : users.setHandle(u, handle);
    }

    private static RequestPostProcessor as(String sub) {
        return oidcLogin().idToken(t -> t.subject(sub));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
        return b.contentType(MediaType.APPLICATION_JSON).content(body).with(csrf());
    }

    private static String deck(String title, String extra) {
        return """
                {"title": "%s", "description": "d", "tags": ["Science", " biology "],
                 "cards": [{"term": "a", "definition": "1"}, {"term": " ", "definition": ""}, {"id": "keep-me", "term": "b", "definition": "2"}]%s}
                """.formatted(title, extra);
    }

    private String create(String sub, String title) throws Exception {
        String body = mvc.perform(json(post("/api/decks"), deck(title, "")).with(as(sub)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    // ---------- auth & csrf ----------

    @Test
    void guestGetsAnonymousMe() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andExpect(jsonPath("$.googleEnabled").value(false))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")));
    }

    @Test
    void apiRequiresSignIn() throws Exception {
        mvc.perform(get("/api/me/decks")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/decks"), deck("x", ""))).andExpect(status().isUnauthorized());
    }

    @Test
    void writesRequireCsrfToken() throws Exception {
        signedUp("s1", "alice");
        mvc.perform(post("/api/decks").with(as("s1")).contentType(MediaType.APPLICATION_JSON).content(deck("x", "")))
                .andExpect(status().isForbidden());
    }

    // ---------- handles ----------

    @Test
    void handleMustBeChosenBeforeUsingDecks() throws Exception {
        signedUp("s1", null);
        mvc.perform(get("/api/me").with(as("s1")))
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.user.needsHandle").value(true));
        mvc.perform(get("/api/me/decks").with(as("s1")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("handle-required"));

        mvc.perform(json(put("/api/me/handle"), "{\"handle\": \"@Alice_01\"}").with(as("s1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.handle").value("alice_01"))
                .andExpect(jsonPath("$.needsHandle").value(false));
        mvc.perform(get("/api/me/decks").with(as("s1"))).andExpect(status().isOk());
    }

    @Test
    void handleRules() throws Exception {
        signedUp("s1", "taken");
        signedUp("s2", null);
        mvc.perform(json(put("/api/me/handle"), "{\"handle\": \"a\"}").with(as("s2")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid-handle"));
        mvc.perform(json(put("/api/me/handle"), "{\"handle\": \"admin\"}").with(as("s2")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("That handle is reserved."));
        mvc.perform(json(put("/api/me/handle"), "{\"handle\": \"taken\"}").with(as("s2")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("handle-taken"));

        mvc.perform(get("/api/handles/taken/availability"))
                .andExpect(jsonPath("$.valid").value(true)).andExpect(jsonPath("$.available").value(false));
        mvc.perform(get("/api/handles/free-one/availability"))
                .andExpect(jsonPath("$.available").value(true));
        mvc.perform(get("/api/handles/taken/availability").with(as("s1")))
                .andExpect(jsonPath("$.available").value(true)); // it's mine
    }

    // ---------- decks ----------

    @Test
    void createReadUpdateDeleteWithVersionCheck() throws Exception {
        signedUp("s1", "alice");
        String body = mvc.perform(json(post("/api/decks"), deck("Biology", "")).with(as("s1")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.cardCount").value(2))           // the blank card is dropped
                .andExpect(jsonPath("$.cards[1].id").value("keep-me")) // client ids are kept
                .andExpect(jsonPath("$.cards[0].id").isNotEmpty())     // missing ids are generated
                .andExpect(jsonPath("$.tags", hasSize(2)))
                .andExpect(jsonPath("$.tags[0]").value("science"))
                .andExpect(jsonPath("$.visibility").value("PRIVATE"))
                .andExpect(jsonPath("$.owner.handle").value("alice"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        mvc.perform(get("/api/decks/" + id).with(as("s1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mine").value(true));

        mvc.perform(json(put("/api/decks/" + id), deck("Biology 2", ", \"version\": 0")).with(as("s1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Biology 2"))
                .andExpect(jsonPath("$.version").value(1));

        mvc.perform(json(put("/api/decks/" + id), deck("Stale edit", ", \"version\": 0")).with(as("s1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version-conflict"))
                .andExpect(jsonPath("$.currentVersion").value(1));

        mvc.perform(json(put("/api/decks/" + id), deck("No version", "")).with(as("s1")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("version-required"));

        mvc.perform(delete("/api/decks/" + id).with(as("s1")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/decks/" + id).with(as("s1"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/decks/not-an-id").with(as("s1"))).andExpect(status().isNotFound());
    }

    @Test
    void privateDecksAreInvisibleToOtherUsers() throws Exception {
        signedUp("s1", "alice");
        signedUp("s2", "bob");
        String id = create("s1", "Secret");
        mvc.perform(get("/api/decks/" + id).with(as("s2"))).andExpect(status().isNotFound());
        mvc.perform(json(put("/api/decks/" + id), deck("Hijack", ", \"version\": 0")).with(as("s2")))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/decks/" + id).with(as("s2")).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(get("/api/me/decks").with(as("s2"))).andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void listPaginatesAndSearches() throws Exception {
        signedUp("s1", "alice");
        for (int i = 1; i <= 24; i++) {
            mvc.perform(json(post("/api/decks"), """
                    {"title": "Deck %d", "cards": [{"term": "t1", "definition": "d"}, {"term": "t2", "definition": "d"},
                     {"term": "t3", "definition": "d"}, {"term": "t4", "definition": "d"}, {"term": "t5", "definition": "d"}]}
                    """.formatted(i)).with(as("s1"))).andExpect(status().isCreated());
        }
        create("s1", "Cell Biology (intro)");

        mvc.perform(get("/api/me/decks?size=10").with(as("s1")))
                .andExpect(jsonPath("$.totalItems").value(25))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.items", hasSize(10)))
                .andExpect(jsonPath("$.items[0].title").value("Cell Biology (intro)")) // newest first
                .andExpect(jsonPath("$.items[*].preview", everyItem(hasSize(lessThanOrEqualTo(4)))))
                .andExpect(jsonPath("$.items[0].cards").doesNotExist());
        mvc.perform(get("/api/me/decks?size=10&page=2").with(as("s1")))
                .andExpect(jsonPath("$.items", hasSize(5)));
        mvc.perform(get("/api/me/decks?q=biology (").with(as("s1")))   // regex characters are escaped
                .andExpect(jsonPath("$.totalItems").value(1));
        mvc.perform(get("/api/me/decks?q=SCIENCE").with(as("s1")))     // exact tag match
                .andExpect(jsonPath("$.totalItems").value(1));
        mvc.perform(get("/api/me/decks?sort=title&size=2").with(as("s1")))
                .andExpect(jsonPath("$.items[0].title").value("Cell Biology (intro)"));
    }

    @Test
    void invalidInputIsRejectedWithReasons() throws Exception {
        signedUp("s1", "alice");
        mvc.perform(json(post("/api/decks"), "{\"title\": \" \", \"cards\": [{\"term\": \"a\"}]}").with(as("s1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"))
                .andExpect(jsonPath("$.errors[0].field").value("title"));
        mvc.perform(json(post("/api/decks"), "{\"title\": \"T\", \"cards\": [{\"term\": \" \"}]}").with(as("s1")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("no-cards"));
        mvc.perform(json(post("/api/decks"), "{\"title\": \"T\", \"tags\": [\"no_underscores!\"], \"cards\": [{\"term\": \"a\"}]}")
                .with(as("s1")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid-tag"));
        mvc.perform(json(post("/api/decks"), "not json").with(as("s1"))).andExpect(status().isBadRequest());
    }

    @Test
    void bulkUploadAndExport() throws Exception {
        signedUp("s1", "alice");
        mvc.perform(json(post("/api/decks/bulk"), "{\"decks\": [" + deck("One", "") + "," + deck("Two", "") + "]}")
                .with(as("s1")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(2));
        mvc.perform(get("/api/me/export").with(as("s1")))
                .andExpect(jsonPath("$.app").value("simple-flashcard"))
                .andExpect(jsonPath("$.decks", hasSize(2)))
                .andExpect(jsonPath("$.decks[0].cards[0].term").value("a"))
                .andExpect(jsonPath("$.decks[0].cards[0].id").doesNotExist());
    }

    @Test
    void testResultsKeepTheBestScore() throws Exception {
        signedUp("s1", "alice");
        String id = create("s1", "Quiz");
        mvc.perform(get("/api/decks/" + id).with(as("s1"))).andExpect(jsonPath("$.progress").value(nullValue()));
        mvc.perform(json(post("/api/decks/" + id + "/test-results"), "{\"correct\": 3, \"total\": 4}").with(as("s1")))
                .andExpect(jsonPath("$.bestTestPct").value(75));
        mvc.perform(json(post("/api/decks/" + id + "/test-results"), "{\"correct\": 1, \"total\": 4}").with(as("s1")))
                .andExpect(jsonPath("$.bestTestPct").value(75))
                .andExpect(jsonPath("$.lastTestPct").value(25))
                .andExpect(jsonPath("$.testsTaken").value(2));
        mvc.perform(get("/api/me/decks").with(as("s1"))).andExpect(jsonPath("$.items[0].bestTestPct").value(75));
        mvc.perform(json(post("/api/decks/" + id + "/test-results"), "{\"correct\": 5, \"total\": 4}").with(as("s1")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void staticSiteIsServed() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/js/app.js")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", not(containsString("html"))));
    }
}
