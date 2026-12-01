package com.simpleflashcard.controller;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.simpleflashcard.security.CurrentUser;
import com.simpleflashcard.service.ApiTokenService;
import com.simpleflashcard.service.ApiTokenService.CreatedToken;
import com.simpleflashcard.service.ApiTokenService.TokenView;

/** Personal access tokens for connecting AI assistants over MCP. Managed from a signed-in browser session. */
@RestController
@RequestMapping("/api/me/tokens")
public class ApiTokenController {

    public record TokenRequest(@Size(max = 60) String name) {
    }

    private final ApiTokenService tokens;
    private final CurrentUser currentUser;

    public ApiTokenController(ApiTokenService tokens, CurrentUser currentUser) {
        this.tokens = tokens;
        this.currentUser = currentUser;
    }

    @GetMapping
    public List<TokenView> list(@AuthenticationPrincipal OidcUser principal) {
        return tokens.list(currentUser.requireWithHandle(principal));
    }

    @PostMapping
    public ResponseEntity<CreatedToken> create(@AuthenticationPrincipal OidcUser principal,
            @Valid @RequestBody TokenRequest body) {
        return ResponseEntity.status(201).body(tokens.create(currentUser.requireWithHandle(principal), body.name()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal OidcUser principal, @PathVariable String id) {
        tokens.revoke(currentUser.requireWithHandle(principal), id);
        return ResponseEntity.noContent().build();
    }
}
