package com.simpleflashcard.controller;

import com.simpleflashcard.security.CurrentUser;
import com.simpleflashcard.service.AccountService;
import com.simpleflashcard.service.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.simpleflashcard.dto.DeckDtos.ExportResponse;
import com.simpleflashcard.service.DeckService;
import com.simpleflashcard.dto.UserDtos.DeleteAccountRequest;
import com.simpleflashcard.dto.UserDtos.HandleAvailability;
import com.simpleflashcard.dto.UserDtos.HandleRequest;
import com.simpleflashcard.dto.UserDtos.MeResponse;
import com.simpleflashcard.dto.UserDtos.SettingsRequest;
import com.simpleflashcard.dto.UserDtos.UserView;

@RestController
@RequestMapping("/api")
public class MeController {

    private final CurrentUser currentUser;
    private final UserService users;
    private final DeckService decks;
    private final AccountService account;
    private final boolean googleEnabled;

    public MeController(CurrentUser currentUser, UserService users, DeckService decks, AccountService account,
            ObjectProvider<ClientRegistrationRepository> clients) {
        this.currentUser = currentUser;
        this.users = users;
        this.decks = decks;
        this.account = account;
        this.googleEnabled = clients.getIfAvailable() != null;
    }

    /** Always 200, so the frontend can tell "guest" from "signed in" without an error in the console. */
    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal OidcUser principal) {
        return currentUser.find(principal)
                .map(u -> new MeResponse(true, googleEnabled, UserView.of(u)))
                .orElseGet(() -> new MeResponse(false, googleEnabled, null));
    }

    @PutMapping("/me/handle")
    public UserView setHandle(@AuthenticationPrincipal OidcUser principal, @Valid @RequestBody HandleRequest body) {
        return UserView.of(users.setHandle(currentUser.require(principal), body.handle()));
    }

    @GetMapping("/handles/{handle}/availability")
    public HandleAvailability availability(@AuthenticationPrincipal OidcUser principal, @PathVariable String handle) {
        return users.availability(handle, currentUser.find(principal).orElse(null));
    }

    @GetMapping("/me/export")
    public ExportResponse export(@AuthenticationPrincipal OidcUser principal) {
        return decks.export(currentUser.requireWithHandle(principal));
    }

    @PutMapping("/me/settings")
    public UserView settings(@AuthenticationPrincipal OidcUser principal, @Valid @RequestBody SettingsRequest body) {
        return UserView.of(users.updateSettings(currentUser.requireWithHandle(principal), body));
    }

    @PostMapping("/me/sign-out-everywhere")
    public ResponseEntity<Void> signOutEverywhere(@AuthenticationPrincipal OidcUser principal, HttpServletRequest request) {
        account.signOutEverywhere(currentUser.require(principal));
        endThisSession(request);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> deleteAccount(@AuthenticationPrincipal OidcUser principal,
            @Valid @RequestBody DeleteAccountRequest body, HttpServletRequest request) {
        account.delete(currentUser.requireWithHandle(principal), body.confirm());
        endThisSession(request);
        return ResponseEntity.noContent().build();
    }

    /** Otherwise the session filter would save this request's session again after we deleted it. */
    private static void endThisSession(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }
}
