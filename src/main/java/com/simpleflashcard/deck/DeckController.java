package com.simpleflashcard.deck;

import java.net.URI;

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

import com.simpleflashcard.common.PageResponse;
import com.simpleflashcard.deck.DeckDtos.BulkRequest;
import com.simpleflashcard.deck.DeckDtos.BulkResult;
import com.simpleflashcard.deck.DeckDtos.DeckInput;
import com.simpleflashcard.deck.DeckDtos.DeckSummary;
import com.simpleflashcard.deck.DeckDtos.DeckView;
import com.simpleflashcard.user.CurrentUser;
import com.simpleflashcard.user.User;

@RestController
@RequestMapping("/api")
public class DeckController {

    private final DeckService decks;
    private final CurrentUser currentUser;

    public DeckController(DeckService decks, CurrentUser currentUser) {
        this.decks = decks;
        this.currentUser = currentUser;
    }

    /** My decks: {@code ?q=} searches title, description and exact tag; {@code sort=updated|created|title}. */
    @GetMapping("/me/decks")
    public PageResponse<DeckSummary> mine(@AuthenticationPrincipal OidcUser principal,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "updated") String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        User user = currentUser.requireWithHandle(principal);
        return decks.listMine(user, q, sort, Math.clamp(page, 0, 10_000), Math.clamp(size, 1, 50));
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

    @GetMapping("/decks/{id}")
    public DeckView get(@AuthenticationPrincipal OidcUser principal, @PathVariable String id) {
        return decks.get(currentUser.requireWithHandle(principal), id);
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
