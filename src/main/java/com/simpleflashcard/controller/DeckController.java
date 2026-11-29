package com.simpleflashcard.controller;

import com.simpleflashcard.service.DeckService;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;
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
import com.simpleflashcard.dto.DeckDtos.BulkRequest;
import com.simpleflashcard.dto.DeckDtos.BulkResult;
import com.simpleflashcard.dto.DeckDtos.DeckInput;
import com.simpleflashcard.dto.DeckDtos.DeckSummary;
import com.simpleflashcard.dto.DeckDtos.DeckView;
import com.simpleflashcard.service.SocialService;
import com.simpleflashcard.service.ViewCounter;
import com.simpleflashcard.security.CurrentUser;
import com.simpleflashcard.model.User;

@RestController
@RequestMapping("/api")
public class DeckController {

    private final DeckService decks;
    private final CurrentUser currentUser;
    private final SocialService social;
    private final ViewCounter views;

    public DeckController(DeckService decks, CurrentUser currentUser, SocialService social, ViewCounter views) {
        this.decks = decks;
        this.currentUser = currentUser;
        this.social = social;
        this.views = views;
    }

    /**
     * My decks: {@code ?q=} searches title, description and exact tag; {@code sort=updated|created|title};
     * {@code visibility=PUBLIC|PRIVATE} filters by who can see a deck.
     */
    @GetMapping("/me/decks")
    public PageResponse<DeckSummary> mine(@AuthenticationPrincipal OidcUser principal,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "updated") String sort,
            @RequestParam(defaultValue = "") String visibility,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        User user = currentUser.requireWithHandle(principal);
        return decks.listMine(user, q, sort, visibility, Math.clamp(page, 0, 10_000), Math.clamp(size, 1, 50));
    }

    @PostMapping("/decks")
    public ResponseEntity<DeckView> create(@AuthenticationPrincipal OidcUser principal,
            @Valid @RequestBody DeckInput input) {
        DeckView created = decks.create(currentUser.requireWithHandle(principal), input);
        return ResponseEntity.created(URI.create("/api/decks/" + created.id())).body(created);
    }

    /** Used once after the first sign-in to upload decks saved in the browser. */
    @PostMapping("/decks/bulk")
    public ResponseEntity<BulkResult> bulk(@AuthenticationPrincipal OidcUser principal,
            @Valid @RequestBody BulkRequest request) {
        return ResponseEntity.status(201).body(decks.createMany(currentUser.requireWithHandle(principal), request.decks()));
    }

    /** Readable without signing in when the deck is public. Counts a view for anyone but the owner. */
    @GetMapping("/decks/{id}")
    public DeckView get(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            HttpServletRequest request) {
        User viewer = currentUser.find(principal).orElse(null);
        DeckView view = decks.get(viewer, id);
        if (viewer != null && !view.mine()) {
            boolean[] flags = social.flags(viewer, view.id());
            view = view.withViewer(flags[0], flags[1]);
        }
        views.record(view, viewer, request);
        return view;
    }

    /** A private copy in your own decks. */
    @PostMapping("/decks/{id}/copy")
    public ResponseEntity<DeckView> copy(@AuthenticationPrincipal OidcUser principal, @PathVariable String id) {
        DeckView copy = decks.copy(currentUser.requireWithHandle(principal), id);
        return ResponseEntity.created(URI.create("/api/decks/" + copy.id())).body(copy);
    }

    @PutMapping("/decks/{id}")
    public DeckView update(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @Valid @RequestBody DeckInput input) {
        return decks.update(currentUser.requireWithHandle(principal), id, input);
    }

    @DeleteMapping("/decks/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal OidcUser principal, @PathVariable String id) {
        decks.delete(currentUser.requireWithHandle(principal), id);
        return ResponseEntity.noContent().build();
    }
}
