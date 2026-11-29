package com.simpleflashcard.config;

import com.simpleflashcard.repository.MongoSessionRepository;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.session.config.annotation.web.http.EnableSpringHttpSession;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

@Configuration(proxyBeanMethods = false)
@EnableSpringHttpSession
public class SessionConfig {

    @Bean
    MongoSessionRepository sessionRepository(MongoTemplate mongo, AppProperties props) {
        return new MongoSessionRepository(mongo, props.session().timeout());
    }

    @Bean
    CookieSerializer cookieSerializer(AppProperties props) {
        DefaultCookieSerializer cookie = new DefaultCookieSerializer();
        cookie.setCookieName(props.session().cookieName());
        cookie.setCookiePath("/");
        cookie.setUseHttpOnlyCookie(true);
        cookie.setSameSite("Lax");
        cookie.setUseSecureCookie(props.session().secureCookie());
        // Persistent cookie, so you stay signed in after closing the browser.
        cookie.setCookieMaxAge((int) props.session().timeout().toSeconds());
        return cookie;
    }
}
