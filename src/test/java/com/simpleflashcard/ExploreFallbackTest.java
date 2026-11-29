package com.simpleflashcard;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.simpleflashcard.service.UserService;

/**
 * ATLAS_SEARCH=true but the index can't be used (here: plain MongoDB, which has no $search at all; on Atlas: an index
 * that's still building or missing). The app must start, and Explore must still answer with plain search.
 */
@SpringBootTest(properties = "app.search.atlas=true")
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class ExploreFallbackTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    UserService users;

    @Test
    void searchFallsBackToPlainQueries() throws Exception {
        users.setHandle(users.recordLogin("f1", "f1@example.com", "Fay", null), "fay");
        mvc.perform(post("/api/decks").with(oidcLogin().idToken(t -> t.subject("f1"))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"title": "Cell biology", "visibility": "PUBLIC",
                         "cards": [{"term": "a", "definition": "b"}, {"term": "c", "definition": "d"}]}"""))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/explore").param("q", "biology"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].title").value("Cell biology"));
    }
}
