package com.simpleflashcard.controller;

import com.simpleflashcard.model.StudyMode;
import com.simpleflashcard.service.StudyService;

import java.util.List;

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

import com.simpleflashcard.dto.DeckDtos.ProgressView;
import com.simpleflashcard.dto.StudyDtos.AnswersRequest;
import com.simpleflashcard.dto.StudyDtos.RecentSession;
import com.simpleflashcard.dto.StudyDtos.SessionSave;
import com.simpleflashcard.dto.StudyDtos.SessionView;
import com.simpleflashcard.dto.StudyDtos.StatsView;
import com.simpleflashcard.dto.StudyDtos.TestResultRequest;
import com.simpleflashcard.security.CurrentUser;

@RestController
@RequestMapping("/api")
public class StudyController {

    private final StudyService study;
    private final CurrentUser currentUser;

    public StudyController(StudyService study, CurrentUser currentUser) {
        this.study = study;
        this.currentUser = currentUser;
    }

    /** The unfinished session to resume, or 204 if there isn't one. */
    @GetMapping("/decks/{id}/study/{mode}")
    public ResponseEntity<SessionView> current(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @PathVariable String mode) {
        return study.current(currentUser.requireWithHandle(principal), id, StudyMode.parse(mode))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("/decks/{id}/study/{mode}")
    public SessionView save(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @PathVariable String mode, @Valid @RequestBody SessionSave body) {
        return study.save(currentUser.requireWithHandle(principal), id, StudyMode.parse(mode), body);
    }

    /** "Start over". */
    @DeleteMapping("/decks/{id}/study/{mode}")
    public ResponseEntity<Void> discard(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @PathVariable String mode) {
        study.discard(currentUser.requireWithHandle(principal), id, StudyMode.parse(mode));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/decks/{id}/answers")
    public ProgressView answers(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @Valid @RequestBody AnswersRequest body) {
        return study.recordAnswers(currentUser.requireWithHandle(principal), id, body.answers());
    }

    @PutMapping("/decks/{id}/cards/{cardId}/star")
    public ProgressView star(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @PathVariable String cardId) {
        return study.star(currentUser.requireWithHandle(principal), id, cardId, true);
    }

    @DeleteMapping("/decks/{id}/cards/{cardId}/star")
    public ProgressView unstar(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @PathVariable String cardId) {
        return study.star(currentUser.requireWithHandle(principal), id, cardId, false);
    }

    @PostMapping("/decks/{id}/test-results")
    public ProgressView testResult(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @Valid @RequestBody TestResultRequest result) {
        return study.recordTest(currentUser.requireWithHandle(principal), id, result);
    }

    @GetMapping("/me/study")
    public List<RecentSession> recent(@AuthenticationPrincipal OidcUser principal,
            @RequestParam(defaultValue = "5") int limit) {
        return study.recent(currentUser.requireWithHandle(principal), Math.clamp(limit, 1, 20));
    }

    @GetMapping("/me/stats")
    public StatsView stats(@AuthenticationPrincipal OidcUser principal) {
        return study.stats(currentUser.requireWithHandle(principal));
    }
}
