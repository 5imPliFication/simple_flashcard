package dev.simpleflashcard;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.simpleflashcard.model.User;
import com.simpleflashcard.repository.UserRepository;
import com.simpleflashcard.service.UserService;

/**
 * DEV ONLY (lives in src/test, never packaged): {@code GET /dev/login?sub=...} signs in a fake user
 * without Google, for local testing and browser end-to-end tests.
 * It sits outside the com.simpleflashcard package so component scanning never picks it up by accident.
 */
@TestConfiguration(proxyBeanMethods = false)
public class DevLoginConfig {

    /** Registered automatically as a member class of this configuration. */
    @RestController
    public static class DevLoginController {

        private final UserService users;
        private final UserRepository repo;
        private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

        public DevLoginController(UserService users, UserRepository repo) {
            this.users = users;
            this.repo = repo;
        }

        @GetMapping("/dev/login")
        public void login(@RequestParam String sub, @RequestParam(defaultValue = "Dev User") String name,
                @RequestParam(defaultValue = "false") boolean admin,
                HttpServletRequest request, HttpServletResponse response) throws IOException {
            String email = sub + "@example.com";
            User user = users.recordLogin(sub, email, name, null);
            if (admin) {
                user.setRole(User.Role.ADMIN);
                repo.save(user);
            }
            OidcIdToken token = OidcIdToken.withTokenValue("dev-token").subject(sub).claim("email", email)
                    .claim("name", name).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600)).build();
            DefaultOidcUser principal = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_USER")), token,
                    IdTokenClaimNames.SUB);
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "google"));
            contexts.saveContext(context, request, response);
            response.sendRedirect("/");
        }
    }
}
