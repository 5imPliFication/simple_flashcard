package com.simpleflashcard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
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

/** Phase 3: share links, likes, bookmarks, views, copies, reports and moderation. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class SocialIntegrationTest {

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
        signedUp("s1", "alice");
        signedUp("s2", "bob");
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

    private String create(String sub, String title, String visibility) throws Exception {
        String body = mvc.perform(json(post("/api/decks"), """
                {"title": "%s", "visibility": "%s", "tags": ["t"], "cards": [{"term": "a", "definition": "1"}, {"term": "b", "definition": "2"}]}
                """.formatted(title, visibility)).with(as(sub)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private Document deckDoc(String id) {
        return mongo.getCollection("decks").find(new Document("_id", new ObjectId(id))).first();
    }

    private long stat(String id, String field) {
        return ((Number) deckDoc(id).get("stats", Document.class).get(field)).longValue();
    }

    // ---------- reading & share links ----------

    @Test
    void guestsCanOpenPublicDecksAndShareLinks() throws Exception {
        String pub = create("s1", "Public", "PUBLIC");
        String priv = create("s1", "Private", "PRIVATE");
        String shareId = deckDoc(pub).getString("shareId");

        mvc.perform(get("/api/decks/" + pub))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mine").value(false))
                .andExpect(jsonPath("$.liked").value(nullValue()))
                .andExpect(jsonPath("$.progress").value(nullValue()));
        mvc.perform(get("/api/decks/" + priv)).andExpect(status().isNotFound());

        mvc.perform(get("/d/" + shareId)).andExpect(status().isFound())
                .andExpect(header().string("Location", "/#/d/" + shareId));
        mvc.perform(get("/api/d/" + shareId)).andExpect(jsonPath("$.id").value(pub));
        String privShare = deckDoc(priv).getString("shareId");
        mvc.perform(get("/api/d/" + privShare)).andExpect(status().isNotFound());
        mvc.perform(get("/api/d/" + privShare).with(as("s1"))).andExpect(jsonPath("$.id").value(priv)); // owner
        mvc.perform(get("/api/d/no$such")).andExpect(status().isNotFound());

        // writes still need an account
        mvc.perform(put("/api/decks/" + pub + "/like").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/decks/" + pub + "/copy").with(csrf())).andExpect(status().isUnauthorized());
    }

    // ---------- likes, bookmarks, views ----------

    @Test
    void likesAndBookmarksToggleAndKeepCounts() throws Exception {
        String pub = create("s1", "Public", "PUBLIC");
        String url = "/api/decks/" + pub;

        mvc.perform(put(url + "/like").with(as("s2")).with(csrf()))
                .andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.count").value(1));
        mvc.perform(put(url + "/like").with(as("s2")).with(csrf()))      // liking twice is harmless
                .andExpect(jsonPath("$.count").value(1));
        mvc.perform(put(url + "/bookmark").with(as("s2")).with(csrf())).andExpect(jsonPath("$.count").value(1));
        mvc.perform(get(url).with(as("s2")))
                .andExpect(jsonPath("$.liked").value(true)).andExpect(jsonPath("$.bookmarked").value(true))
                .andExpect(jsonPath("$.stats.likes").value(1));
        mvc.perform(get("/api/me/bookmarks").with(as("s2")))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].ownerHandle").value("alice"))
                .andExpect(jsonPath("$.items[0].likes").value(1));
        mvc.perform(get("/api/users/alice/decks")).andExpect(jsonPath("$.items[0].likes").value(1));

        mvc.perform(delete(url + "/like").with(as("s2")).with(csrf()))
                .andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.count").value(0));
        mvc.perform(delete(url + "/like").with(as("s2")).with(csrf())).andExpect(jsonPath("$.count").value(0));

        mvc.perform(put(url + "/like").with(as("s1")).with(csrf()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("own-deck"));
        String priv = create("s1", "Private", "PRIVATE");
        mvc.perform(put("/api/decks/" + priv + "/like").with(as("s2")).with(csrf())).andExpect(status().isNotFound());

        assertThat(deckDoc(pub).get("version")).as("likes must not bump the deck version").isEqualTo(0L);

        // a bookmarked deck that goes private drops out of the list
        mvc.perform(json(put(url), """
                {"title": "Public", "version": 0, "visibility": "PRIVATE", "cards": [{"term": "a"}]}""").with(as("s1")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/me/bookmarks").with(as("s2"))).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void viewsCountOncePerViewerPerDayAndNeverTheOwner() throws Exception {
        String pub = create("s1", "Public", "PUBLIC");
        mvc.perform(get("/api/decks/" + pub).with(as("s1")));
        mvc.perform(get("/api/decks/" + pub).with(as("s2")));
        mvc.perform(get("/api/decks/" + pub).with(as("s2")));
        mvc.perform(get("/api/decks/" + pub));                                  // a guest
        mvc.perform(get("/api/decks/" + pub));
        mvc.perform(get("/api/decks/" + pub).header("User-Agent", "Other browser"));
        assertThat(stat(pub, "views")).isEqualTo(3);
    }

    // ---------- copies ----------

    @Test
    void copyingMakesAPrivateDeckAndCountsOnTheOriginal() throws Exception {
        String pub = create("s1", "Spanish", "PUBLIC");
        String body = mvc.perform(post("/api/decks/" + pub + "/copy").with(as("s2")).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.visibility").value("PRIVATE"))
                .andExpect(jsonPath("$.title").value("Spanish"))
                .andExpect(jsonPath("$.owner.handle").value("bob"))
                .andExpect(jsonPath("$.copiedFrom.ownerHandle").value("alice"))
                .andExpect(jsonPath("$.cards", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        assertThat(stat(pub, "copies")).isEqualTo(1);
        mvc.perform(get("/api/me/decks").with(as("s2"))).andExpect(jsonPath("$.totalItems").value(1));

        mvc.perform(post("/api/decks/" + pub + "/copy").with(as("s1")).with(csrf()))
                .andExpect(jsonPath("$.title").value("Spanish (copy)"))
                .andExpect(jsonPath("$.copiedFrom").value(nullValue()));
        assertThat(stat(pub, "copies")).isEqualTo(1);

        // the copy is independent: deleting the original leaves it
        mvc.perform(delete("/api/decks/" + pub).with(as("s1")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/decks/" + JsonPath.read(body, "$.id")).with(as("s2"))).andExpect(status().isOk());
    }

    // ---------- reports & moderation ----------

    @Test
    void reportsAreReviewedByAdmins() throws Exception {
        signedUp("s3", "carol");
        String pub = create("s1", "Dodgy deck", "PUBLIC");
        String report = """
                {"reason": "SPAM", "details": "Links to a shop"}""";

        mvc.perform(json(post("/api/decks/" + pub + "/reports"), report).with(as("s2"))).andExpect(status().isCreated());
        mvc.perform(json(post("/api/decks/" + pub + "/reports"), report).with(as("s2")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("already-reported"));
        mvc.perform(json(post("/api/decks/" + pub + "/reports"), report).with(as("s1")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("own-deck"));
        mvc.perform(json(post("/api/decks/" + pub + "/reports"), "{\"reason\": \"NOPE\"}").with(as("s3")))
                .andExpect(status().isBadRequest());
        assertThat(deckDoc(pub).get("moderation", Document.class).get("reportCount")).isEqualTo(1);

        mvc.perform(get("/api/admin/reports").with(as("s2")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("admin-only"));
        mongo.getCollection("users").updateOne(new Document("handle", "carol"),
                new Document("$set", new Document("role", "ADMIN")));

        String list = mvc.perform(get("/api/admin/reports").with(as("s3")))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].deckTitle").value("Dodgy deck"))
                .andExpect(jsonPath("$.items[0].ownerHandle").value("alice"))
                .andExpect(jsonPath("$.items[0].reporterHandle").value("bob"))
                .andExpect(jsonPath("$.items[0].details").value("Links to a shop"))
                .andReturn().getResponse().getContentAsString();
        String reportId = JsonPath.read(list, "$.items[0].id");

        // dismiss: closed, and bob may report again later
        mvc.perform(post("/api/admin/reports/" + reportId + "/dismiss").with(as("s3")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/reports?status=dismissed").with(as("s3"))).andExpect(jsonPath("$.items", hasSize(1)));
        mvc.perform(post("/api/admin/reports/" + reportId + "/dismiss").with(as("s3")).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(json(post("/api/decks/" + pub + "/reports"), report).with(as("s2"))).andExpect(status().isCreated());

        // hide: gone for everyone but the owner (and admins); open reports are resolved
        mvc.perform(json(put("/api/admin/decks/" + pub + "/hidden"), "{\"hidden\": true}").with(as("s3")))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/decks/" + pub)).andExpect(status().isNotFound());
        mvc.perform(get("/api/decks/" + pub).with(as("s2"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/d/" + deckDoc(pub).getString("shareId"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/users/alice")).andExpect(jsonPath("$.publicDecks").value(0));
        mvc.perform(get("/api/decks/" + pub).with(as("s1"))).andExpect(jsonPath("$.hidden").value(true));
        mvc.perform(get("/api/decks/" + pub).with(as("s3"))).andExpect(status().isOk());
        mvc.perform(get("/api/admin/reports").with(as("s3"))).andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(get("/api/admin/reports?status=resolved").with(as("s3")))
                .andExpect(jsonPath("$.items[0].deckHidden").value(true));
        assertThat(deckDoc(pub).get("version")).isEqualTo(0L);

        mvc.perform(json(put("/api/admin/decks/" + pub + "/hidden"), "{\"hidden\": false}").with(as("s3")))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/decks/" + pub)).andExpect(status().isOk());
    }

    // ---------- cleanup ----------

    @Test
    void deletingAccountsAndDecksCleansUp() throws Exception {
        signedUp("s3", "carol");
        String pub = create("s1", "Public", "PUBLIC");
        for (String sub : List.of("s2", "s3")) {
            mvc.perform(put("/api/decks/" + pub + "/like").with(as(sub)).with(csrf()));
            mvc.perform(put("/api/decks/" + pub + "/bookmark").with(as(sub)).with(csrf()));
        }
        mvc.perform(json(post("/api/decks/" + pub + "/reports"), "{\"reason\": \"OTHER\"}").with(as("s2")));
        assertThat(stat(pub, "likes")).isEqualTo(2);

        mvc.perform(json(delete("/api/me"), "{\"confirm\": \"bob\"}").with(as("s2"))).andExpect(status().isNoContent());
        assertThat(stat(pub, "likes")).isEqualTo(1);
        assertThat(stat(pub, "bookmarks")).isEqualTo(1);
        assertThat(deckDoc(pub).get("moderation", Document.class).get("reportCount")).isEqualTo(0);
        assertThat(mongo.getCollection("reports").countDocuments()).isZero();

        mvc.perform(delete("/api/decks/" + pub).with(as("s1")).with(csrf())).andExpect(status().isNoContent());
        assertThat(mongo.getCollection("likes").countDocuments()).isZero();
        assertThat(mongo.getCollection("bookmarks").countDocuments()).isZero();
        assertThat(mongo.getCollection("deckViews").countDocuments()).isZero();
    }
}
