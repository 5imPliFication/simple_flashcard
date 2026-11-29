package com.simpleflashcard.auth;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;

import com.simpleflashcard.config.AppProperties;

/**
 * Registers Google as the sign-in provider, but only when GOOGLE_CLIENT_ID is set.
 * Without it the app still runs; the UI just hides "Sign in" and works in guest mode.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression("T(org.springframework.util.StringUtils).hasText('${app.google.client-id:}')")
public class GoogleClientConfig {

    @Bean
    ClientRegistrationRepository clientRegistrationRepository(AppProperties props) {
        ClientRegistration google = CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId(props.google().clientId())
                .clientSecret(props.google().clientSecret())
                .redirectUri(props.baseUrlWithoutSlash() + "/login/oauth2/code/{registrationId}")
                .scope("openid", "email", "profile")
                .build();
        return new InMemoryClientRegistrationRepository(google);
    }
}
