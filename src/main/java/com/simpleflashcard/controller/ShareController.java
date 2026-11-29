package com.simpleflashcard.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.simpleflashcard.dto.DeckDtos.DeckRef;
import com.simpleflashcard.service.DeckService;
import com.simpleflashcard.security.CurrentUser;

/** Share links: https://…/d/{shareId}. The page itself is the single-page app; the API resolves the id. */
@RestController
public class ShareController {

    private final DeckService decks;
    private final CurrentUser currentUser;

    public ShareController(DeckService decks, CurrentUser currentUser) {
        this.decks = decks;
        this.currentUser = currentUser;
    }

    @GetMapping("/d/{shareId}")
    public ResponseEntity<Void> page(@PathVariable String shareId) {
        if (!shareId.matches("^[A-Za-z0-9]{1,20}$")) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.status(HttpStatus.FOUND).header("Location", "/#/d/" + shareId).build();
    }

    @GetMapping("/api/d/{shareId}")
    public DeckRef resolve(@AuthenticationPrincipal OidcUser principal, @PathVariable String shareId) {
        return new DeckRef(decks.byShareId(currentUser.find(principal).orElse(null), shareId).getId());
    }
}
