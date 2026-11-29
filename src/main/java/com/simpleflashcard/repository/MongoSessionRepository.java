package com.simpleflashcard.repository;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Date;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import org.bson.Document;
import org.bson.types.Binary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.session.MapSession;
import org.springframework.session.SessionRepository;

/**
 * Stores HTTP sessions in the {@code sessions} collection.
 *
 * <ul>
 *   <li>The document id is the SHA-256 of the session id, so the raw id only ever lives in the cookie.</li>
 *   <li>{@code expireAt} has a TTL index, so MongoDB deletes expired sessions by itself.</li>
 *   <li>{@code principal} (the Google subject) lets us sign a user out everywhere later.</li>
 * </ul>
 */
public class MongoSessionRepository implements SessionRepository<MapSession> {

    public static final String COLLECTION = "sessions";
    private static final String SECURITY_CONTEXT = "SPRING_SECURITY_CONTEXT";
    private static final Logger log = LoggerFactory.getLogger(MongoSessionRepository.class);

    private final MongoTemplate mongo;
    private final Duration maxInactive;

    public MongoSessionRepository(MongoTemplate mongo, Duration maxInactive) {
        this.mongo = mongo;
        this.maxInactive = maxInactive;
    }

    @Override
    public MapSession createSession() {
        MapSession session = new MapSession();
        session.setMaxInactiveInterval(maxInactive);
        return session;
    }

    @Override
    public void save(MapSession session) {
        MongoCollection<Document> sessions = collection();
        String originalId = session.getOriginalId();
        if (originalId != null && !originalId.equals(session.getId())) {
            // The id changed (e.g. on sign-in, to prevent session fixation): drop the old record.
            sessions.deleteOne(Filters.eq("_id", key(originalId)));
        }
        Map<String, Object> attributes = new HashMap<>();
        for (String name : session.getAttributeNames()) {
            attributes.put(name, session.getAttribute(name));
        }
        Document doc = new Document("_id", key(session.getId()))
                .append("principal", principal(attributes))
                .append("createdAt", Date.from(session.getCreationTime()))
                .append("lastAccessedAt", Date.from(session.getLastAccessedTime()))
                .append("maxInactiveSeconds", session.getMaxInactiveInterval().toSeconds())
                .append("expireAt", Date.from(session.getLastAccessedTime().plus(session.getMaxInactiveInterval())))
                .append("attributes", new Binary(serialize(attributes)));
        sessions.replaceOne(Filters.eq("_id", doc.get("_id")), doc, new ReplaceOptions().upsert(true));
    }

    @Override
    public MapSession findById(String id) {
        Document doc = collection().find(Filters.eq("_id", key(id))).first();
        if (doc == null) {
            return null;
        }
        try {
            MapSession session = new MapSession(id);
            session.setCreationTime(doc.getDate("createdAt").toInstant());
            session.setLastAccessedTime(doc.getDate("lastAccessedAt").toInstant());
            session.setMaxInactiveInterval(Duration.ofSeconds(doc.getLong("maxInactiveSeconds")));
            if (session.isExpired()) {
                deleteById(id);
                return null;
            }
            deserialize(doc.get("attributes", Binary.class).getData()).forEach(session::setAttribute);
            return session;
        } catch (RuntimeException | IOException | ClassNotFoundException e) {
            // Usually a session written by an older version of the app. Treat it as signed out.
            log.info("Discarding unreadable session: {}", e.toString());
            deleteById(id);
            return null;
        }
    }

    @Override
    public void deleteById(String id) {
        collection().deleteOne(Filters.eq("_id", key(id)));
    }

    /** Signs a user out on every device. */
    public long deleteByPrincipal(String principal) {
        return collection().deleteMany(Filters.eq("principal", principal)).getDeletedCount();
    }

    private MongoCollection<Document> collection() {
        return mongo.getCollection(COLLECTION);
    }

    private static String principal(Map<String, Object> attributes) {
        if (attributes.get(SECURITY_CONTEXT) instanceof SecurityContext ctx && ctx.getAuthentication() != null) {
            return ctx.getAuthentication().getName();
        }
        return null;
    }

    static String key(String sessionId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(sessionId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] serialize(Map<String, Object> attributes) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(attributes);
        } catch (IOException e) {
            throw new IllegalStateException("Could not serialize session", e);
        }
        return bytes.toByteArray();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> deserialize(byte[] data) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(data))) {
            return (Map<String, Object>) in.readObject();
        }
    }
}
