package com.simpleflashcard.controller;

import com.simpleflashcard.service.SocialService;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.simpleflashcard.dto.PageResponse;
import com.simpleflashcard.dto.DeckDtos.DeckSummary;
import com.simpleflashcard.dto.SocialDtos.ReactionView;
import com.simpleflashcard.dto.SocialDtos.ReportRequest;
import com.simpleflashcard.security.CurrentUser;

@RestController
@RequestMapping("/api")
public class SocialController {

    private final SocialService social;
    private final CurrentUser currentUser;

    public SocialController(SocialService social, CurrentUser currentUser) {
        this.social = social;
        this.currentUser = currentUser;
    }

    @PutMapping("/decks/{id}/like")
    public ReactionView like(@AuthenticationPrincipal OidcUser principal, @PathVariable String id) {
        return social.like(currentUser.requireWithHandle(principal), id, true);
    }

    @DeleteMapping("/decks/{id}/like")
    public ReactionView unlike(@AuthenticationPrincipal OidcUser principal, @PathVariable String id) {
        return social.like(currentUser.requireWithHandle(principal), id, false);
    }

    @PutMapping("/decks/{id}/bookmark")
    public ReactionView bookmark(@AuthenticationPrincipal OidcUser principal, @PathVariable String id) {
        return social.bookmark(currentUser.requireWithHandle(principal), id, true);
    }

    @DeleteMapping("/decks/{id}/bookmark")
    public ReactionView unbookmark(@AuthenticationPrincipal OidcUser principal, @PathVariable String id) {
        return social.bookmark(currentUser.requireWithHandle(principal), id, false);
    }

    @GetMapping("/me/bookmarks")
    public PageResponse<DeckSummary> bookmarks(@AuthenticationPrincipal OidcUser principal,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return social.bookmarks(currentUser.requireWithHandle(principal), Math.clamp(page, 0, 10_000),
                Math.clamp(size, 1, 50));
    }

    @PostMapping("/decks/{id}/reports")
    public ResponseEntity<Void> report(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @Valid @RequestBody ReportRequest body) {
        social.report(currentUser.requireWithHandle(principal), id, body);
        return ResponseEntity.status(201).build();
    }
}
