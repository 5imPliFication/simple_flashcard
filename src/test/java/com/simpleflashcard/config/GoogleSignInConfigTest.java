package com.simpleflashcard.config;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import com.simpleflashcard.TestcontainersConfig;

@SpringBootTest(properties = {
        "app.google.client-id=test-client-id",
        "app.google.client-secret=test-secret",
        "app.base-url=https://flashcards.example.com/",
        "app.session.secure-cookie=true"})
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class GoogleSignInConfigTest {

    @Autowired
    MockMvc mvc;

    @Test
    void meReportsGoogleSignInAsAvailable() throws Exception {
        mvc.perform(get("/api/me")).andExpect(jsonPath("$.googleEnabled").value(true));
    }

    @Test
    void signInRedirectsToGoogleWithPkceAndASecureSessionCookie() throws Exception {
        mvc.perform(get("/oauth2/authorization/google"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", allOf(
                        containsString("https://accounts.google.com/o/oauth2/v2/auth"),
                        containsString("client_id=test-client-id"),
                        containsString("scope=openid%20email%20profile"),
                        containsString("code_challenge="),
                        containsString("code_challenge_method=S256"),
                        containsString("nonce="),
                        containsString("prompt=select_account"),
                        containsString("redirect_uri=https://flashcards.example.com/login/oauth2/code/google"))))
                .andExpect(header().stringValues("Set-Cookie", hasItem(allOf(
                        containsString("SF_SESSION="), containsString("HttpOnly"), containsString("Secure"),
                        containsString("SameSite=Lax")))));
    }
}
