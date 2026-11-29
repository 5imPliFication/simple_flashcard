package com.simpleflashcard.dto;

import com.simpleflashcard.model.User;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.simpleflashcard.model.Visibility;

public final class UserDtos {

    private UserDtos() {
    }

    /** The signed-in user, as they see themselves. */
    public record UserView(String id, String handle, String name, String email, String avatarUrl, String bio,
            String role, boolean needsHandle, Visibility defaultVisibility, String timeZone, Instant createdAt) {

        public static UserView of(User u) {
            return new UserView(u.getId(), u.getHandle(), u.getName(), u.getEmail(), u.getAvatarUrl(), u.getBio(),
                    u.getRole().name(), u.getHandle() == null, u.getSettings().defaultVisibility(),
                    u.getSettings().timeZone(), u.getCreatedAt());
        }
    }

    /** What anyone can see on /u/{handle}. No email. */
    public record PublicProfile(String handle, String name, String avatarUrl, String bio, Instant joinedAt,
            long publicDecks) {
    }

    public record MeResponse(boolean authenticated, boolean googleEnabled, UserView user) {
    }

    public record HandleRequest(@NotBlank @Size(max = 40) String handle) {
    }

    public record HandleAvailability(String handle, boolean valid, boolean available, String message) {
    }

    /** Every field is optional: null leaves it unchanged. */
    public record SettingsRequest(@Size(max = 160) String bio, Visibility defaultVisibility,
            @Size(max = 64) String timeZone) {
    }

    /** The user types their handle to confirm. */
    public record DeleteAccountRequest(@NotBlank @Size(max = 40) String confirm) {
    }
}
