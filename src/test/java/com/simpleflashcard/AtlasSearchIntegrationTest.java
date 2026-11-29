package com.simpleflashcard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import com.jayway.jsonpath.JsonPath;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.simpleflashcard.service.UserService;

/**
 * Explore through the real Atlas Search engine (mongodb-atlas-local), with the index the app creates at startup
 * from resources/atlas/decks_search.json.
 */
@SpringBootTest(properties = "app.search.atlas=true")
@AutoConfigureMockMvc
@Import(AtlasTestcontainersConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AtlasSearchIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    MongoTemplate mongo;
    @Autowired
    UserService users;

    @BeforeAll
    void seed() throws Exception {
        users.setHandle(users.recordLogin("s1", "s1@example.com", "Alice", null), "alice");
        deck("Cell biology", "Organelles, membranes and the nucleus", "biology", "PUBLIC",
                "{\"term\": \"mitochondria\", \"definition\": \"makes energy\"}, {\"term\": \"ribosome\", \"definition\": \"makes proteins\"}");
        deck("JLPT N4 kanji · Unit 13", "Hán Việt, nghĩa, On/Kun", "kanji", "PUBLIC",
                "{\"term\": \"半\", \"definition\": \"BÁN · Một nửa\"}, {\"term\": \"開\", \"definition\": \"KHAI · Mở\"}");
        deck("Revision mix", "Odds and ends", "misc", "PUBLIC",
                "{\"term\": \"biology terms\", \"definition\": \"from the cell chapter\"}, {\"term\": \"x\", \"definition\": \"y\"}");
        deck("Private biology", "biology", "biology", "PRIVATE",
                "{\"term\": \"a\", \"definition\": \"b\"}, {\"term\": \"c\", \"definition\": \"d\"}");
        String hidden = deck("Hidden biology", "biology", "biology", "PUBLIC",
                "{\"term\": \"a\", \"definition\": \"b\"}, {\"term\": \"c\", \"definition\": \"d\"}");
        mongo.getCollection("decks").updateOne(new Document("_id", new ObjectId(hidden)),
                new Document("$set", new Document("moderation.hidden", true)));

        // The index builds in the background (meanwhile Explore falls back to plain search, which is what
        // "queryable" waits out), then catches up with new documents within a second or two.
        long deadline = System.currentTimeMillis() + 180_000;
        while (!queryable() || titles("ribosome").isEmpty()) {
            assertThat(System.currentTimeMillis()).as("search index ready in time").isLessThan(deadline);
            Thread.sleep(500);
        }
    }

    private String deck(String title, String desc, String tag, String visibility, String cards) throws Exception {
        String body = mvc.perform(post("/api/decks").with(oidcLogin().idToken(t -> t.subject("s1"))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "%s", "description": "%s", "tags": ["%s"], "visibility": "%s", "cards": [%s]}
                        """.formatted(title, desc, tag, visibility, cards)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private boolean queryable() {
        for (Document idx : mongo.getCollection("decks").listSearchIndexes()) {
            if ("decks_search".equals(idx.getString("name")) && Boolean.TRUE.equals(idx.getBoolean("queryable"))) {
                return true;
            }
        }
        return false;
    }

    private List<String> titles(String query) throws Exception {
        String body = mvc.perform(get("/api/explore").param("q", query)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.items[*].title");
    }

    @Test
    void theAppCreatedTheIndex() {
        List<String> names = mongo.getCollection("decks").listSearchIndexes().map(d -> d.getString("name"))
                .into(new java.util.ArrayList<>());
        assertThat(names).contains("decks_search");
    }

    @Test
    void ranksTitleMatchesFirstAndSkipsPrivateAndHiddenDecks() throws Exception {
        assertThat(titles("biology")).containsExactly("Cell biology", "Revision mix");
    }

    @Test
    void toleratesTyposAndAccents() throws Exception {
        assertThat(titles("biolgy")).contains("Cell biology");           // one letter missing
        assertThat(titles("mitocondria")).containsExactly("Cell biology"); // typo in a card term
        assertThat(titles("ban mot nua")).containsExactly("JLPT N4 kanji · Unit 13");  // BÁN · Một nửa
        assertThat(titles("han viet")).containsExactly("JLPT N4 kanji · Unit 13");
    }

    @Test
    void findsKanjiAndCardContents() throws Exception {
        assertThat(titles("半")).containsExactly("JLPT N4 kanji · Unit 13");
        assertThat(titles("ribosome")).containsExactly("Cell biology");
        assertThat(titles("alice")).hasSize(3);                          // owner handle
    }

    @Test
    void combinesTextWithFilters() throws Exception {
        String body = mvc.perform(get("/api/explore").param("q", "biology").param("tag", "misc"))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.items[*].title")).containsExactly("Revision mix");
        body = mvc.perform(get("/api/explore").param("q", "biology").param("length", "long"))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<Integer>read(body, "$.totalItems")).isZero();
    }
}
