package com.simpleflashcard.social;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HexFormat;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoWriteException;
import jakarta.servlet.http.HttpServletRequest;
import org.bson.Document;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import com.simpleflashcard.deck.DeckDtos.DeckView;
import com.simpleflashcard.deck.DeckService;
import com.simpleflashcard.deck.Visibility;
import com.simpleflashcard.user.User;

/**
 * Counts views of public decks: at most one per viewer per deck per day, and never the owner's own.
 * Guests are told apart by a hash of IP and browser; nothing readable is stored, and the records expire after 2 days.
 */
@Component
public class ViewCounter {

    private final MongoTemplate mongo;
    private final DeckService decks;

    public ViewCounter(MongoTemplate mongo, DeckService decks) {
        this.mongo = mongo;
        this.decks = decks;
    }

    public void record(DeckView deck, User viewer, HttpServletRequest request) {
        if (deck.mine() || deck.hidden() || deck.visibility() != Visibility.PUBLIC) {
            return;
        }
        String who = viewer != null ? "u:" + viewer.getId()
                : "g:" + request.getRemoteAddr() + "|" + request.getHeader("User-Agent");
        String key = sha256(deck.id() + "|" + who + "|" + LocalDate.now(ZoneOffset.UTC));
        try {
            mongo.getCollection(SocialService.VIEWS).insertOne(new Document("_id", key)
                    .append("deckId", SocialService.oid(deck.id())).append("createdAt", new Date()));
        } catch (MongoWriteException e) {
            if (e.getError().getCategory() == ErrorCategory.DUPLICATE_KEY) {
                return; // already counted today
            }
            throw e;
        }
        decks.bumpStat(deck.id(), "stats.views", 1);
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
