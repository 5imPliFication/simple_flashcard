package com.simpleflashcard.user;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import com.simpleflashcard.deck.Visibility;

@Document("users")
public class User {

    public enum Role { USER, ADMIN }

    /** {@code timeZone} is an IANA id from the browser (e.g. "Asia/Ho_Chi_Minh"); it decides where a study day ends. */
    public record Settings(Visibility defaultVisibility, String timeZone) {
        public static Settings defaults() {
            return new Settings(Visibility.PRIVATE, null);
        }

        public Visibility defaultVisibility() {
            return defaultVisibility == null ? Visibility.PRIVATE : defaultVisibility;
        }

        public ZoneId zone() {
            try {
                return timeZone == null ? ZoneOffset.UTC : ZoneId.of(timeZone);
            } catch (DateTimeException e) {
                return ZoneOffset.UTC;
            }
        }
    }

    @Id
    private String id;
    private String googleSub;
    private String email;
    private String name;
    private String avatarUrl;
    /** Chosen on first sign-in; null until then. */
    private String handle;
    private String bio = "";
    private Role role = Role.USER;
    private Settings settings = Settings.defaults();
    private Instant createdAt;
    private Instant lastLoginAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getGoogleSub() { return googleSub; }
    public void setGoogleSub(String googleSub) { this.googleSub = googleSub; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
    public String getHandle() { return handle; }
    public void setHandle(String handle) { this.handle = handle; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public Settings getSettings() { return settings == null ? Settings.defaults() : settings; }
    public void setSettings(Settings settings) { this.settings = settings; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(Instant lastLoginAt) { this.lastLoginAt = lastLoginAt; }
}
