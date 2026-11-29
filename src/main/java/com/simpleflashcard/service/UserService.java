package com.simpleflashcard.service;

import com.simpleflashcard.model.User;
import com.simpleflashcard.repository.UserRepository;
import com.simpleflashcard.util.Handles;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import org.bson.Document;
import org.bson.types.ObjectId;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.model.Deck;
import com.simpleflashcard.model.Visibility;
import com.simpleflashcard.dto.UserDtos.HandleAvailability;
import com.simpleflashcard.dto.UserDtos.SettingsRequest;

@Service
public class UserService {

    private final UserRepository users;
    private final MongoTemplate mongo;

    public UserService(UserRepository users, MongoTemplate mongo) {
        this.users = users;
        this.mongo = mongo;
    }

    /** Creates or refreshes the user record after a successful Google sign-in. */
    public User recordLogin(String googleSub, String email, String name, String avatarUrl) {
        Instant now = Instant.now();
        User user = users.findByGoogleSub(googleSub).orElseGet(() -> {
            User u = new User();
            u.setGoogleSub(googleSub);
            u.setCreatedAt(now);
            return u;
        });
        String newName = name == null || name.isBlank() ? email : name;
        boolean ownerCopyChanged = user.getId() != null
                && (!Objects.equals(newName, user.getName()) || !Objects.equals(avatarUrl, user.getAvatarUrl()));
        user.setEmail(email);
        user.setName(newName);
        user.setAvatarUrl(avatarUrl);
        user.setLastLoginAt(now);
        try {
            user = users.save(user);
        } catch (DuplicateKeyException firstLoginRace) {
            return users.findByGoogleSub(googleSub).orElseThrow();
        }
        if (ownerCopyChanged) {
            syncOwnerCopy(user);
        }
        return user;
    }

    public User updateSettings(User user, SettingsRequest in) {
        if (in.bio() != null) {
            user.setBio(in.bio().strip());
        }
        Visibility visibility = in.defaultVisibility() != null ? in.defaultVisibility() : user.getSettings().defaultVisibility();
        String timeZone = user.getSettings().timeZone();
        if (in.timeZone() != null) {
            try {
                timeZone = ZoneId.of(in.timeZone()).getId();
            } catch (DateTimeException e) {
                throw ApiException.badRequest("invalid-time-zone", "Unknown time zone.");
            }
        }
        user.setSettings(new User.Settings(visibility, timeZone));
        return users.save(user);
    }

    public Optional<User> findByHandle(String raw) {
        return users.findByHandle(Handles.normalize(raw));
    }

    public HandleAvailability availability(String raw, User current) {
        String handle = Handles.normalize(raw);
        Optional<String> problem = Handles.problem(handle);
        if (problem.isPresent()) {
            return new HandleAvailability(handle, false, false, problem.get());
        }
        boolean mine = current != null && handle.equals(current.getHandle());
        boolean free = mine || users.findByHandle(handle).isEmpty();
        return new HandleAvailability(handle, true, free, free ? "Available." : "That handle is already taken.");
    }

    public User setHandle(User user, String raw) {
        String handle = Handles.normalize(raw);
        Handles.problem(handle).ifPresent(msg -> {
            throw ApiException.badRequest("invalid-handle", msg);
        });
        if (handle.equals(user.getHandle())) {
            return user;
        }
        if (users.findByHandle(handle).isPresent()) {
            throw handleTaken();
        }
        user.setHandle(handle);
        try {
            users.save(user);
        } catch (DuplicateKeyException race) {
            throw handleTaken();
        }
        syncOwnerCopy(user);
        return user;
    }

    /**
     * Decks carry a copy of the owner's public details for fast listing; keep it in sync.
     * Raw collection on purpose: updateMulti(…, Deck.class) would bump every deck's version.
     */
    private void syncOwnerCopy(User user) {
        Document owner = new Document("handle", user.getHandle()).append("name", user.getName())
                .append("avatarUrl", user.getAvatarUrl());
        mongo.getCollection("decks").updateMany(Filters.eq("ownerId", new ObjectId(user.getId())),
                Updates.set("owner", owner));
    }

    private static ApiException handleTaken() {
        return new ApiException(HttpStatus.CONFLICT, "handle-taken", "That handle is already taken.");
    }
}
