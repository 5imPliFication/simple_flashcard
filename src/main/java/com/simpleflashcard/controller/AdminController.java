package com.simpleflashcard.controller;

import com.simpleflashcard.model.Report;
import com.simpleflashcard.service.ModerationService;

import java.util.Locale;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.dto.PageResponse;
import com.simpleflashcard.dto.SocialDtos.HiddenRequest;
import com.simpleflashcard.dto.SocialDtos.ReportView;
import com.simpleflashcard.security.CurrentUser;

/** Moderation. The role is read from the user record on every request, so promoting someone needs no re-login. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final ModerationService moderation;
    private final CurrentUser currentUser;

    public AdminController(ModerationService moderation, CurrentUser currentUser) {
        this.moderation = moderation;
        this.currentUser = currentUser;
    }

    @GetMapping("/reports")
    public PageResponse<ReportView> reports(@AuthenticationPrincipal OidcUser principal,
            @RequestParam(defaultValue = "open") String status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        currentUser.requireAdmin(principal);
        Report.Status s;
        try {
            s = Report.Status.valueOf(status.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid-status", "Status is open, resolved or dismissed.");
        }
        return moderation.list(s, Math.clamp(page, 0, 10_000), Math.clamp(size, 1, 50));
    }

    @PutMapping("/decks/{id}/hidden")
    public ResponseEntity<Void> hide(@AuthenticationPrincipal OidcUser principal, @PathVariable String id,
            @RequestBody HiddenRequest body) {
        moderation.setHidden(currentUser.requireAdmin(principal), id, body.hidden());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/reports/{id}/dismiss")
    public ResponseEntity<Void> dismiss(@AuthenticationPrincipal OidcUser principal, @PathVariable String id) {
        moderation.dismiss(currentUser.requireAdmin(principal), id);
        return ResponseEntity.noContent().build();
    }
}
