package com.simpleflashcard.service;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.bson.types.ObjectId;

import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.model.ApiToken;
import com.simpleflashcard.model.User;
import com.simpleflashcard.repository.UserRepository;

/** Personal access tokens for the MCP endpoint. */
@Service
public class ApiTokenService {

    public static final String PREFIX = "sfc_";
    static final int MAX_PER_USER = 10;
    /** "Last used" doesn't need to be exact; skip the write on every single call. */
    private static final Duration TOUCH_EVERY = Duration.ofMinutes(5);

    public record TokenView(String id, String name, String prefix, Instant createdAt, Instant lastUsedAt) {
        static TokenView of(ApiToken t) {
            return new TokenView(t.getId(), t.getName(), t.getPrefix(), t.getCreatedAt(), t.getLastUsedAt());
        }
    }

    /** {@code token} is only ever returned here. */
    public record CreatedToken(TokenView info, String token) {
    }

    private final MongoTemplate mongo;
    private final UserRepository users;
    private final SecureRandom random = new SecureRandom();

    public ApiTokenService(MongoTemplate mongo, UserRepository users) {
        this.mongo = mongo;
        this.users = users;
    }

    public List<TokenView> list(User user) {
        return mongo.find(query(where("userId").is(user.getId())).with(Sort.by(Sort.Direction.DESC, "createdAt")),
                ApiToken.class).stream().map(TokenView::of).toList();
    }

    public CreatedToken create(User user, String name) {
        if (mongo.count(query(where("userId").is(user.getId())), ApiToken.class) >= MAX_PER_USER) {
            throw new ApiException(HttpStatus.CONFLICT, "too-many-tokens",
                    "You can have up to " + MAX_PER_USER + " tokens. Revoke one you no longer use.");
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ApiToken t = new ApiToken();
        t.setUserId(user.getId());
        t.setName(name == null || name.isBlank() ? "AI assistant" : name.strip());
        t.setTokenHash(hash(raw));
        t.setPrefix(raw.substring(0, PREFIX.length() + 6));
        t.setCreatedAt(Instant.now());
        return new CreatedToken(TokenView.of(mongo.insert(t)), raw);
    }

    public void revoke(User user, String id) {
        boolean removed = ObjectId.isValid(id) && mongo.remove(
                query(where("id").is(id).and("userId").is(user.getId())), ApiToken.class).getDeletedCount() > 0;
        if (!removed) {
            throw ApiException.notFound("Token");
        }
    }

    /** The user a bearer token belongs to, if the token is valid. */
    public Optional<User> authenticate(String raw) {
        if (raw == null || !raw.startsWith(PREFIX) || raw.length() > 100) {
            return Optional.empty();
        }
        ApiToken t = mongo.findOne(query(where("tokenHash").is(hash(raw))), ApiToken.class);
        if (t == null) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        if (t.getLastUsedAt() == null || t.getLastUsedAt().plus(TOUCH_EVERY).isBefore(now)) {
            mongo.updateFirst(query(where("id").is(t.getId())), new Update().set("lastUsedAt", now), ApiToken.class);
        }
        return users.findById(t.getUserId());
    }

    /** For account deletion. */
    public void deleteAllFor(User user) {
        mongo.remove(query(where("userId").is(user.getId())), ApiToken.class);
    }

    private static String hash(String raw) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
