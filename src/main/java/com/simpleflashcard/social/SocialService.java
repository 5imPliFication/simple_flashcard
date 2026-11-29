package com.simpleflashcard.social;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Projections;
import com.mongodb.client.model.Sorts;
import org.bson.Document;
import org.bson.conversions.Bson;
import org.bson.types.ObjectId;

import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.simpleflashcard.common.ApiException;
import com.simpleflashcard.common.PageResponse;
import com.simpleflashcard.deck.Deck;
import com.simpleflashcard.deck.DeckDtos.DeckSummary;
import com.simpleflashcard.deck.DeckService;
import com.simpleflashcard.social.SocialDtos.ReactionView;
import com.simpleflashcard.social.SocialDtos.ReportRequest;
import com.simpleflashcard.user.User;

/**
 * Likes, bookmarks and reports. Likes and bookmarks are one small document each (unique per user and deck);
 * the deck keeps a running total in {@code stats} so lists can show counts without counting.
 */
@Service
public class SocialService {

    static final String LIKES = "likes";
    static final String BOOKMARKS = "bookmarks";
    static final String VIEWS = "deckViews";

    private final MongoTemplate mongo;
    private final DeckService decks;

    public SocialService(MongoTemplate mongo, DeckService decks) {
        this.mongo = mongo;
        this.decks = decks;
    }

    // ---------- likes & bookmarks ----------

    public ReactionView like(User user, String deckId, boolean on) {
        return toggle(user, deckId, on, LIKES, "likes");
    }

    public ReactionView bookmark(User user, String deckId, boolean on) {
        return toggle(user, deckId, on, BOOKMARKS, "bookmarks");
    }

    private ReactionView toggle(User user, String deckId, boolean on, String collection, String stat) {
        Deck deck = decks.readable(user, deckId);
        if (deck.isOwnedBy(user.getId())) {
            throw ApiException.badRequest("own-deck", "That's your own deck.");
        }
        MongoCollection<Document> c = mongo.getCollection(collection);
        Bson key = mine(user, deck.getId());
        int delta = 0;
        if (on) {
            try {
                c.insertOne(new Document("userId", oid(user.getId())).append("deckId", oid(deck.getId()))
                        .append("createdAt", new Date()));
                delta = 1;
            } catch (MongoWriteException e) {
                if (e.getError().getCategory() != ErrorCategory.DUPLICATE_KEY) {
                    throw e;
                }
            }
        } else if (c.deleteOne(key).getDeletedCount() > 0) {
            delta = -1;
        }
        decks.bumpStat(deck.getId(), "stats." + stat, delta);
        return new ReactionView(on, stat(deck.getId(), stat));
    }

    /** {liked, bookmarked} for one viewer. */
    public boolean[] flags(User user, String deckId) {
        Bson key = mine(user, deckId);
        return new boolean[] {
            mongo.getCollection(LIKES).countDocuments(key) > 0,
            mongo.getCollection(BOOKMARKS).countDocuments(key) > 0,
        };
    }

    /** Your saved decks, most recently saved first. Decks that went private or were hidden drop out. */
    public PageResponse<DeckSummary> bookmarks(User user, int page, int size) {
        MongoCollection<Document> c = mongo.getCollection(BOOKMARKS);
        Bson mineFilter = Filters.eq("userId", oid(user.getId()));
        List<String> ids = new ArrayList<>();
        c.find(mineFilter).sort(Sorts.descending("createdAt", "_id")).skip(page * size).limit(size)
                .projection(Projections.include("deckId"))
                .forEach(d -> ids.add(d.getObjectId("deckId").toHexString()));
        Map<String, DeckSummary> found = decks.summaries(user, ids);
        List<DeckSummary> items = ids.stream().map(found::get).filter(s -> s != null).toList();
        return PageResponse.of(items, page, size, c.countDocuments(mineFilter));
    }

    // ---------- reports ----------

    public void report(User user, String deckId, ReportRequest in) {
        Deck deck = decks.readable(user, deckId);
        if (deck.isOwnedBy(user.getId())) {
            throw ApiException.badRequest("own-deck", "You can't report your own deck.");
        }
        Report r = new Report();
        r.setDeckId(deck.getId());
        r.setReporterId(user.getId());
        r.setReason(in.reason());
        r.setDetails(in.details() == null ? "" : in.details().strip());
        r.setCreatedAt(Instant.now());
        try {
            mongo.insert(r);
        } catch (DuplicateKeyException alreadyOpen) {
            throw new ApiException(HttpStatus.CONFLICT, "already-reported",
                    "You've already reported this deck. A moderator will look at it.");
        }
        decks.bumpStat(deck.getId(), "moderation.reportCount", 1);
    }

    // ---------- cleanup ----------

    @EventListener
    void onDecksDeleted(DeckService.DecksDeleted event) {
        Bson filter = Filters.in("deckId", event.deckIds().stream().map(SocialService::oid).toList());
        for (String c : List.of(LIKES, BOOKMARKS, VIEWS)) {
            mongo.getCollection(c).deleteMany(filter);
        }
        mongo.getCollection("reports").deleteMany(filter);
    }

    /** For account deletion: take back this user's likes, bookmarks and open reports from other people's decks. */
    public void deleteAllFor(User user) {
        Bson byUser = Filters.eq("userId", oid(user.getId()));
        for (String[] c : new String[][] {{LIKES, "stats.likes"}, {BOOKMARKS, "stats.bookmarks"}}) {
            mongo.getCollection(c[0]).find(byUser).projection(Projections.include("deckId"))
                    .forEach(d -> decks.bumpStat(d.getObjectId("deckId").toHexString(), c[1], -1));
            mongo.getCollection(c[0]).deleteMany(byUser);
        }
        mongo.find(query(where("reporterId").is(user.getId()).and("status").is(Report.Status.OPEN)), Report.class)
                .forEach(r -> decks.bumpStat(r.getDeckId(), "moderation.reportCount", -1));
        mongo.remove(query(where("reporterId").is(user.getId())), Report.class);
    }

    // ---------- helpers ----------

    private long stat(String deckId, String stat) {
        Document d = mongo.getCollection("decks").find(Filters.eq("_id", oid(deckId)))
                .projection(Projections.include("stats." + stat)).first();
        Document stats = d == null ? null : d.get("stats", Document.class);
        return stats == null || stats.get(stat) == null ? 0 : ((Number) stats.get(stat)).longValue();
    }

    private static Bson mine(User user, String deckId) {
        return Filters.and(Filters.eq("userId", oid(user.getId())), Filters.eq("deckId", oid(deckId)));
    }

    static ObjectId oid(String id) {
        return new ObjectId(id);
    }
}
