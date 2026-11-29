package com.simpleflashcard.security;

import com.simpleflashcard.model.User;
import com.simpleflashcard.repository.UserRepository;

import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import com.simpleflashcard.exception.ApiException;

/** Looks up our {@link User} for the signed-in Google principal. */
@Component
public class CurrentUser {

    private final UserRepository users;

    public CurrentUser(UserRepository users) {
        this.users = users;
    }

    public Optional<User> find(OidcUser principal) {
        return principal == null ? Optional.empty() : users.findByGoogleSub(principal.getSubject());
    }

    public User require(OidcUser principal) {
        return find(principal).orElseThrow(ApiException::unauthorized);
    }

    /** Most features need a handle, which is chosen right after the first sign-in. */
    public User requireWithHandle(OidcUser principal) {
        User user = require(principal);
        if (user.getHandle() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "handle-required", "Choose a handle first.");
        }
        return user;
    }

    /** 403 for anyone whose user record isn't ADMIN (see docs/SETUP.md for how to promote yourself). */
    public User requireAdmin(OidcUser principal) {
        User user = requireWithHandle(principal);
        if (user.getRole() != User.Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "admin-only", "Only moderators can do that.");
        }
        return user;
    }
}
