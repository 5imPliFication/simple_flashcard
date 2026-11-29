package com.simpleflashcard;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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

import com.simpleflashcard.service.ExploreService;
import com.simpleflashcard.service.UserService;

/** Phase 4: Explore without Atlas Search (plain MongoDB queries). AtlasSearchIntegrationTest covers the index. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class ExploreIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    MongoTemplate mongo;
    @Autowired
    UserService users;
    @Autowired
    ExploreService explore;

    @BeforeEach
    void seed() throws Exception {
        for (String c : List.of("users", "decks", "deckProgress", "studySessions", "likes", "bookmarks", "reports")) {
            mongo.getCollection(c).deleteMany(new Document());
        }
        users.setHandle(users.recordLogin("s1", "s1@example.com", "Alice", null), "alice");
        users.setHandle(users.recordLogin("s2", "s2@example.com", "Bob", null), "bob");
        deck("s1", "Cell biology", "Organelles and membranes", "biology,science", 5, "PUBLIC", 3);
        deck("s1", "Spanish verbs", "Common -ar verbs", "spanish", 25, "PUBLIC", 9);
        deck("s2", "Kanji unit 13", "JLPT N4", "kanji,japanese", 60, "PUBLIC", 1);
        deck("s2", "Secret notes", "biology", "biology", 5, "PRIVATE", 0);
        String hidden = deck("s2", "Spam biology", "buy now", "biology", 5, "PUBLIC", 50);
        mongo.getCollection("decks").updateOne(new Document("_id", new ObjectId(hidden)),
                new Document("$set", new Document("moderation.hidden", true)));
        explore.forgetTags();
    }

    /** Creates a deck with n cards ("term 1"…) and sets its like count directly. */
    private String deck(String sub, String title, String desc, String tags, int n, String visibility, int likes)
            throws Exception {
        String cards = IntStream.rangeClosed(1, n).mapToObj(i -> "{\"term\": \"term " + i + "\", \"definition\": \"d\"}")
                .collect(Collectors.joining(","));
        String tagJson = String.join(",", List.of(tags.split(",")).stream().map(t -> "\"" + t + "\"").toList());
        String body = mvc.perform(post("/api/decks").with(oidcLogin().idToken(t -> t.subject(sub))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "%s", "description": "%s", "tags": [%s], "visibility": "%s", "cards": [%s]}
                        """.formatted(title, desc, tagJson, visibility, cards)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        mongo.getCollection("decks").updateOne(new Document("_id", new ObjectId(id)),
                new Document("$set", new Document("stats.likes", (long) likes)));
        return id;
    }

    @Test
    void browsesPublicDecksByPopularityOrNewest() throws Exception {
        mvc.perform(get("/api/explore"))                                     // no sign-in needed
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.items[*].title").value(contains("Spanish verbs", "Cell biology", "Kanji unit 13")))
                .andExpect(jsonPath("$.items[0].ownerHandle").value("alice"))
                .andExpect(jsonPath("$.items[0].likes").value(9))
                .andExpect(jsonPath("$.items[0].preview", hasSize(4)))
                .andExpect(jsonPath("$.items[0].known").doesNotExist());
        mvc.perform(get("/api/explore?sort=new"))
                .andExpect(jsonPath("$.items[*].title").value(contains("Kanji unit 13", "Spanish verbs", "Cell biology")));
        mvc.perform(get("/api/explore?size=2&page=1")).andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void filtersByTagAndLength() throws Exception {
        mvc.perform(get("/api/explore?tag=Biology"))
                .andExpect(jsonPath("$.items[*].title").value(contains("Cell biology")));
        mvc.perform(get("/api/explore?length=short")).andExpect(jsonPath("$.items[*].title").value(contains("Cell biology")));
        mvc.perform(get("/api/explore?length=medium")).andExpect(jsonPath("$.items[*].title").value(contains("Spanish verbs")));
        mvc.perform(get("/api/explore?length=long")).andExpect(jsonPath("$.items[*].title").value(contains("Kanji unit 13")));
        mvc.perform(get("/api/explore?length=huge")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid-length"));
        mvc.perform(get("/api/explore?sort=random")).andExpect(status().isBadRequest());
    }

    @Test
    void searchesTitlesDescriptionsTagsOwnersAndTerms() throws Exception {
        mvc.perform(get("/api/explore?q=BIOLOGY"))                            // private and hidden decks never show
                .andExpect(jsonPath("$.items[*].title").value(contains("Cell biology")));
        mvc.perform(get("/api/explore?q=-ar verbs")).andExpect(jsonPath("$.totalItems").value(1));
        mvc.perform(get("/api/explore?q=japanese")).andExpect(jsonPath("$.items[*].title").value(contains("Kanji unit 13")));
        mvc.perform(get("/api/explore?q=@alice"))
                .andExpect(jsonPath("$.items[*].title").value(containsInAnyOrder("Spanish verbs", "Cell biology")));
        mvc.perform(get("/api/explore?q=term 42")).andExpect(jsonPath("$.items[*].title").value(contains("Kanji unit 13")));
        mvc.perform(get("/api/explore?q=nothing like this")).andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void listsPopularTags() throws Exception {
        mvc.perform(get("/api/explore/tags"))
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[*].tag").value(containsInAnyOrder("biology", "science", "spanish", "kanji", "japanese")))
                .andExpect(jsonPath("$[?(@.tag == 'biology')].decks").value(contains(1))); // not the private/hidden ones
        mvc.perform(get("/api/explore/tags?limit=2")).andExpect(jsonPath("$", hasSize(2)));
    }
}
