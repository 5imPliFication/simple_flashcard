package com.simpleflashcard;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Kept in its own application context on purpose: MockMvc's csrf() helper (used by the other tests)
 * swaps the CSRF token repository in the shared context, after which no real cookie is written.
 */
@SpringBootTest(properties = "test.context=csrf-cookie")
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class CsrfCookieTest {

    @Autowired
    MockMvc mvc;

    @Test
    void firstResponseIssuesAReadableCsrfCookie() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andExpect(cookie().httpOnly("XSRF-TOKEN", false));
    }
}
