package com.simpleflashcard.user;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Rules for public handles like {@code @simpi}. */
public final class Handles {

    /** 3–24 chars of a-z, 0-9, '-' or '_', starting and ending with a letter or digit. */
    private static final Pattern VALID = Pattern.compile("^[a-z0-9][a-z0-9_-]{1,22}[a-z0-9]$");

    private static final Set<String> RESERVED = Set.of(
            "admin", "administrator", "moderator", "mod", "staff", "support", "help", "official", "system", "root",
            "api", "app", "about", "settings", "explore", "library", "welcome", "login", "logout", "signin", "signup",
            "oauth2", "me", "new", "edit", "deck", "decks", "d", "u", "user", "users", "report", "reports",
            "simpleflashcard", "simple-flashcard", "null", "undefined", "anonymous", "guest");

    private Handles() {
    }

    public static String normalize(String raw) {
        String h = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return h.startsWith("@") ? h.substring(1) : h;
    }

    /** Returns a message describing what's wrong, or empty if the handle is acceptable. */
    public static Optional<String> problem(String handle) {
        if (!VALID.matcher(handle).matches()) {
            return Optional.of("Use 3–24 characters: letters, numbers, - or _, starting and ending with a letter or number.");
        }
        if (RESERVED.contains(handle)) {
            return Optional.of("That handle is reserved.");
        }
        return Optional.empty();
    }
}
