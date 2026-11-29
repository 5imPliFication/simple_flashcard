package com.simpleflashcard.controller;

import com.simpleflashcard.model.User;
import com.simpleflashcard.service.UserService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.dto.PageResponse;
import com.simpleflashcard.dto.DeckDtos.DeckSummary;
import com.simpleflashcard.service.DeckService;
import com.simpleflashcard.dto.UserDtos.PublicProfile;

/** Public profiles. Readable without signing in. */
@RestController
@RequestMapping("/api/users/{handle}")
public class ProfileController {

    private final UserService users;
    private final DeckService decks;

    public ProfileController(UserService users, DeckService decks) {
        this.users = users;
        this.decks = decks;
    }

    @GetMapping
    public PublicProfile profile(@PathVariable String handle) {
        User u = find(handle);
        return new PublicProfile(u.getHandle(), u.getName(), u.getAvatarUrl(), u.getBio(), u.getCreatedAt(),
                decks.countPublic(u.getId()));
    }

    @GetMapping("/decks")
    public PageResponse<DeckSummary> publicDecks(@PathVariable String handle,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return decks.listPublic(find(handle).getId(), Math.clamp(page, 0, 10_000), Math.clamp(size, 1, 50));
    }

    private User find(String handle) {
        return users.findByHandle(handle).orElseThrow(() -> ApiException.notFound("User"));
    }
}
