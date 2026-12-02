package com.simpleflashcard;

import com.simpleflashcard.model.Deck;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import com.jayway.jsonpath.JsonPath;
import org.bson.Document;
import org.bson.types.ObjectId;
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

/** Phase 2: study sessions, per-card stats, streaks, settings, profiles, account deletion. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class StudyIntegrationTest {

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
        return users.setHandle(users.recordLogin(sub, sub + "@example.com", "User " + sub, null), handle);
    }

    private static RequestPostProcessor as(String sub) {
        return oidcLogin().idToken(t -> t.subject(sub));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) {
        return b.contentType(MediaType.APPLICATION_JSON).content(body).with(csrf());
    }

    /** A deck with cards "c1", "c2", "c3". */
    private String create(String sub, String title, String extra) throws Exception {
        String body = mvc.perform(json(post("/api/decks"), """
                {"title": "%s", "cards": [{"id": "c1", "term": "a", "definition": "1"},
                  {"id": "c2", "term": "b", "definition": "2"}, {"id": "c3", "term": "c", "definition": "3"}]%s}
                """.formatted(title, extra)).with(as(sub)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private static String save(String extra) {
        return """
                {"state": {"order": ["c2", "c3"], "index": 1, "side": "term", "shuffled": true,
                           "mastered": ["c1"], "attempts": 2, "correct": 1, "misses": {"c2": 1}},
                 "done": 1, "total": 3%s}
                """.formatted(extra);
    }

    // ---------- sessions ----------

    @Test
    void sessionsCanBeSavedResumedFinishedAndDiscarded() throws Exception {
        signedUp("s1", "alice");
        String id = create("s1", "Deck", "");
        String url = "/api/decks/" + id + "/study/learn";

        mvc.perform(get(url).with(as("s1"))).andExpect(status().isNoContent());
        mvc.perform(json(put(url), save("")).with(as("s1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("learn"));
        mvc.perform(get(url).with(as("s1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state.order", hasSize(2)))
                .andExpect(jsonPath("$.state.misses.c2").value(1))
                .andExpect(jsonPath("$.done").value(1));
        mvc.perform(get("/api/decks/" + id + "/study/flash").with(as("s1"))).andExpect(status().isNoContent());
        mvc.perform(get("/api/me/study").with(as("s1")))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].title").value("Deck"))
                .andExpect(jsonPath("$[0].total").value(3));

        // finishing hides it; starting again reuses the same record
        mvc.perform(json(put(url), save(", \"finished\": true")).with(as("s1"))).andExpect(status().isOk());
        mvc.perform(get(url).with(as("s1"))).andExpect(status().isNoContent());
        mvc.perform(get("/api/me/study").with(as("s1"))).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(json(put(url), save("")).with(as("s1"))).andExpect(status().isOk());
        assertThat(mongo.getCollection("studySessions").countDocuments()).isEqualTo(1);
        Document deckDoc = mongo.getCollection("decks").find().first();
        assertThat(deckDoc.get("stats", Document.class).get("studies")).isEqualTo(2L);
        assertThat(deckDoc.get("version")).as("studying must not bump the deck version").isEqualTo(0L);

        mvc.perform(delete(url).with(as("s1")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(url).with(as("s1"))).andExpect(status().isNoContent());

        mvc.perform(get("/api/decks/" + id + "/study/nope").with(as("s1"))).andExpect(status().isNotFound());
        mvc.perform(json(put(url), save("").replace("\"c2\", \"c3\"", "\"$where\"")).with(as("s1")))
                .andExpect(status().isBadRequest());
    }

    // ---------- starred cards ----------

    @Test
    void cardsCanBeStarredUnstarredAndDropWithTheCard() throws Exception {
        signedUp("s1", "alice");
        signedUp("s2", "bob");
        String id = create("s1", "Deck", "");
        String star = "/api/decks/" + id + "/cards/%s/star";

        mvc.perform(put(star.formatted("c1")).with(as("s1")).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.starred", hasSize(1)));
        mvc.perform(put(star.formatted("c1")).with(as("s1")).with(csrf()))
                .andExpect(jsonPath("$.starred", hasSize(1)));
        mvc.perform(put(star.formatted("c2")).with(as("s1")).with(csrf()))
                .andExpect(jsonPath("$.starred", hasSize(2)));
        mvc.perform(delete(star.formatted("c2")).with(as("s1")).with(csrf()))
                .andExpect(jsonPath("$.starred[0]").value("c1")).andExpect(jsonPath("$.starred", hasSize(1)));
        mvc.perform(get("/api/decks/" + id).with(as("s1")))
                .andExpect(jsonPath("$.progress.starred[0]").value("c1"));

        mvc.perform(put(star.formatted("nope")).with(as("s1")).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(put(star.formatted("c1")).with(as("s2")).with(csrf())).andExpect(status().isNotFound());

        // removing the card from the deck removes its star
        mvc.perform(json(put("/api/decks/" + id), """
                {"title": "Deck", "version": 0, "cards": [{"id": "c2", "term": "b", "definition": "2"}]}
                """).with(as("s1"))).andExpect(status().isOk());
        mvc.perform(get("/api/decks/" + id).with(as("s1")))
                .andExpect(jsonPath("$.progress.starred", hasSize(0)));
    }

    @Test
    void sessionsOnOtherPeoplesPrivateDecksAreNotFound() throws Exception {
        signedUp("s1", "alice");
        signedUp("s2", "bob");
        String id = create("s1", "Secret", "");
        mvc.perform(get("/api/decks/" + id + "/study/flash").with(as("s2"))).andExpect(status().isNotFound());
        mvc.perform(json(put("/api/decks/" + id + "/study/flash"), save("")).with(as("s2")))
                .andExpect(status().isNotFound());
    }

    // ---------- per-card stats ----------

    @Test
    void answersBuildPerCardStatsAndEditsPruneThem() throws Exception {
        signedUp("s1", "alice");
        String id = create("s1", "Deck", "");
        String answers = """
                , "answers": [{"cardId": "c1", "correct": true}, {"cardId": "c2", "correct": false},
                              {"cardId": "c3", "correct": false}, {"cardId": "c3", "correct": true},
                              {"cardId": "gone", "correct": true}]""";
        mvc.perform(json(put("/api/decks/" + id + "/study/learn"), save(answers)).with(as("s1")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/decks/" + id).with(as("s1")))
                .andExpect(jsonPath("$.progress.cards.c1.correct").value(1))
                .andExpect(jsonPath("$.progress.cards.c2.wrong").value(1))
                .andExpect(jsonPath("$.progress.cards.c2.last").value(false))
                .andExpect(jsonPath("$.progress.cards.c3.last").value(true))
                .andExpect(jsonPath("$.progress.cards.gone").doesNotExist())
                .andExpect(jsonPath("$.progress.known").value(1))   // c1
                .andExpect(jsonPath("$.progress.weak").value(1));   // c2 missed last; c3 (wrong, then right) is "learning"

        mvc.perform(json(post("/api/decks/" + id + "/test-results"), """
                {"correct": 2, "total": 2, "answers": [{"cardId": "c2", "correct": true}, {"cardId": "c3", "correct": true}]}
                """).with(as("s1")))
                .andExpect(jsonPath("$.bestTestPct").value(100))
                .andExpect(jsonPath("$.known").value(2))   // c1, c3
                .andExpect(jsonPath("$.weak").value(0));
        mvc.perform(get("/api/me/decks").with(as("s1"))).andExpect(jsonPath("$.items[0].known").value(2));
        mvc.perform(json(post("/api/decks/" + id + "/answers"), "{\"answers\": [{\"cardId\": \"c2\", \"correct\": false}]}")
                .with(as("s1")))
                .andExpect(jsonPath("$.cards.c2.wrong").value(2))
                .andExpect(jsonPath("$.weak").value(1))
                .andExpect(jsonPath("$.known").value(2));

        // removing c1 from the deck drops its stats
        mvc.perform(json(put("/api/decks/" + id), """
                {"title": "Deck", "version": 0, "cards": [{"id": "c2", "term": "b", "definition": "2"},
                  {"id": "c3", "term": "c", "definition": "3"}]}""").with(as("s1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.progress.cards.c1").doesNotExist())
                .andExpect(jsonPath("$.progress.known").value(1));
    }

    // ---------- streaks ----------

    @Test
    void streaksCountConsecutiveDaysInTheUsersTimeZone() throws Exception {
        User alice = signedUp("s1", "alice");
        mvc.perform(json(put("/api/me/settings"), "{\"timeZone\": \"Asia/Ho_Chi_Minh\"}").with(as("s1")))
                .andExpect(jsonPath("$.timeZone").value("Asia/Ho_Chi_Minh"));
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        for (int ago : new int[] {1, 2, 5, 6, 7}) {
            mongo.getCollection("studyDays").insertOne(new Document("userId", new ObjectId(alice.getId()))
                    .append("day", today.minusDays(ago).toString()).append("cards", 10));
        }
        mvc.perform(get("/api/me/stats").with(as("s1")))
                .andExpect(jsonPath("$.streak").value(2))        // yesterday still counts
                .andExpect(jsonPath("$.longestStreak").value(3))
                .andExpect(jsonPath("$.today").value(0))
                .andExpect(jsonPath("$.totalCards").value(50))
                .andExpect(jsonPath("$.recent", hasSize(5)));

        String id = create("s1", "Deck", "");
        mvc.perform(json(put("/api/decks/" + id + "/study/flash"), save(", \"seen\": 3")).with(as("s1")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/me/stats").with(as("s1")))
                .andExpect(jsonPath("$.streak").value(3))
                .andExpect(jsonPath("$.today").value(3));

        mvc.perform(json(put("/api/me/settings"), "{\"timeZone\": \"Mars/Olympus\"}").with(as("s1")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid-time-zone"));
    }

    // ---------- settings, visibility, profiles ----------

    @Test
    void publicDecksShowOnTheProfileAndCanBeStudiedByOthers() throws Exception {
        signedUp("s1", "alice");
        signedUp("s2", "bob");
        mvc.perform(json(put("/api/me/settings"), "{\"bio\": \" Biology student \", \"defaultVisibility\": \"PUBLIC\"}")
                .with(as("s1")))
                .andExpect(jsonPath("$.bio").value("Biology student"))
                .andExpect(jsonPath("$.defaultVisibility").value("PUBLIC"));
        String pub = create("s1", "Shared deck", "");                          // uses the new default
        create("s1", "Private deck", ", \"visibility\": \"PRIVATE\"");

        mvc.perform(get("/api/users/ALICE"))                                     // no sign-in needed
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.handle").value("alice"))
                .andExpect(jsonPath("$.bio").value("Biology student"))
                .andExpect(jsonPath("$.publicDecks").value(1))
                .andExpect(content().string(not(containsString("example.com"))));
        mvc.perform(get("/api/users/alice/decks"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].title").value("Shared deck"))
                .andExpect(jsonPath("$.items[0].known").doesNotExist());
        mvc.perform(get("/api/users/nobody")).andExpect(status().isNotFound());

        mvc.perform(get("/api/decks/" + pub).with(as("s2")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mine").value(false));
        mvc.perform(json(put("/api/decks/" + pub + "/study/learn"), save("")).with(as("s2"))).andExpect(status().isOk());
        mvc.perform(json(put("/api/decks/" + pub), "{\"title\": \"Mine now\", \"version\": 0, \"cards\": [{\"term\": \"x\"}]}")
                .with(as("s2"))).andExpect(status().isNotFound());

        // switching it back to private hides it again
        mvc.perform(json(put("/api/decks/" + pub), """
                {"title": "Shared deck", "version": 0, "visibility": "PRIVATE", "cards": [{"term": "x"}]}""")
                .with(as("s1"))).andExpect(jsonPath("$.visibility").value("PRIVATE"));
        mvc.perform(get("/api/users/alice")).andExpect(jsonPath("$.publicDecks").value(0));
        mvc.perform(get("/api/decks/" + pub).with(as("s2"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/me/study").with(as("s2"))).andExpect(jsonPath("$", hasSize(0)));
    }

    // ---------- account ----------

    @Test
    void signOutEverywhereEndsAllSessions() throws Exception {
        signedUp("s1", "alice");
        for (String k : List.of("k1", "k2")) {
            mongo.getCollection("sessions").insertOne(new Document("_id", k).append("principal", "s1"));
        }
        mongo.getCollection("sessions").insertOne(new Document("_id", "k3").append("principal", "someone-else"));
        mvc.perform(post("/api/me/sign-out-everywhere").with(as("s1")).with(csrf())).andExpect(status().isNoContent());
        assertThat(mongo.getCollection("sessions").countDocuments(new Document("principal", "s1"))).isZero();
        assertThat(mongo.getCollection("sessions").countDocuments()).isEqualTo(1);
    }

    @Test
    void deletingTheAccountRemovesEverything() throws Exception {
        signedUp("s1", "alice");
        signedUp("s2", "bob");
        String pub = create("s1", "Shared", ", \"visibility\": \"PUBLIC\"");
        String bobs = create("s2", "Bob's", "");
        mvc.perform(json(put("/api/decks/" + pub + "/study/learn"), save(", \"answers\": [{\"cardId\": \"c1\", \"correct\": true}]"))
                .with(as("s2"))).andExpect(status().isOk());
        mvc.perform(json(put("/api/decks/" + bobs + "/study/flash"), save(", \"seen\": 1")).with(as("s1")))
                .andExpect(status().isNotFound()); // alice can't see bob's private deck
        mvc.perform(json(put("/api/decks/" + pub + "/study/flash"), save(", \"seen\": 2")).with(as("s1")))
                .andExpect(status().isOk());
        mongo.getCollection("sessions").insertOne(new Document("_id", "k1").append("principal", "s1"));

        mvc.perform(json(delete("/api/me"), "{\"confirm\": \"bob\"}").with(as("s1")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("confirm-mismatch"));
        mvc.perform(json(delete("/api/me"), "{\"confirm\": \"@Alice\"}").with(as("s1"))).andExpect(status().isNoContent());

        assertThat(mongo.getCollection("users").countDocuments()).isEqualTo(1);           // bob
        assertThat(mongo.getCollection("decks").countDocuments()).isEqualTo(1);           // bob's
        assertThat(mongo.getCollection("deckProgress").countDocuments()).isZero();        // incl. bob's on alice's deck
        assertThat(mongo.getCollection("studySessions").countDocuments()).isZero();
        assertThat(mongo.getCollection("studyDays").countDocuments()).isEqualTo(1);       // bob's
        assertThat(mongo.getCollection("sessions").countDocuments()).isZero();
        mvc.perform(get("/api/me").with(as("s1"))).andExpect(jsonPath("$.authenticated").value(false));
    }
}
