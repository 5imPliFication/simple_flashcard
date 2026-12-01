package com.simpleflashcard.config;

import static org.springframework.data.mongodb.core.query.Criteria.where;

import java.time.Duration;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.stereotype.Component;

import com.simpleflashcard.model.ApiToken;
import com.simpleflashcard.model.Deck;
import com.simpleflashcard.model.DeckProgress;
import com.simpleflashcard.repository.MongoSessionRepository;
import com.simpleflashcard.model.Report;
import com.simpleflashcard.model.StudyDay;
import com.simpleflashcard.model.StudySession;
import com.simpleflashcard.model.User;

/** Creates the indexes at startup. Creating an index that already exists is a no-op. */
@Component
public class MongoIndexes implements ApplicationRunner {

    private final MongoTemplate mongo;

    public MongoIndexes(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void run(ApplicationArguments args) {
        var users = mongo.indexOps(User.class);
        users.createIndex(new Index().on("googleSub", Direction.ASC).unique().named("googleSub_unique"));
        // Partial: users without a handle yet (null) don't collide with each other.
        users.createIndex(new Index().on("handle", Direction.ASC).unique().named("handle_unique")
                .partial(PartialIndexFilter.of(where("handle").type(2))));

        var decks = mongo.indexOps(Deck.class);
        decks.createIndex(new Index().on("ownerId", Direction.ASC).on("updatedAt", Direction.DESC)
                .named("owner_updated"));
        decks.createIndex(new Index().on("shareId", Direction.ASC).unique().named("shareId_unique"));
        // Explore without text: popular / newest public decks, and by tag.
        decks.createIndex(new Index().on("visibility", Direction.ASC).on("stats.likes", Direction.DESC)
                .on("stats.studies", Direction.DESC).on("stats.views", Direction.DESC).named("public_popular"));
        decks.createIndex(new Index().on("visibility", Direction.ASC).on("publishedAt", Direction.DESC)
                .named("public_new"));
        decks.createIndex(new Index().on("tags", Direction.ASC).named("tags"));

        var progress = mongo.indexOps(DeckProgress.class);
        progress.createIndex(new Index().on("userId", Direction.ASC).on("deckId", Direction.ASC).unique()
                .named("user_deck_unique"));
        progress.createIndex(new Index().on("deckId", Direction.ASC).named("deck"));

        var study = mongo.indexOps(StudySession.class);
        study.createIndex(new Index().on("userId", Direction.ASC).on("deckId", Direction.ASC).on("mode", Direction.ASC)
                .unique().named("user_deck_mode_unique"));
        study.createIndex(new Index().on("userId", Direction.ASC).on("finished", Direction.ASC)
                .on("updatedAt", Direction.DESC).named("user_recent"));
        study.createIndex(new Index().on("deckId", Direction.ASC).named("deck"));

        mongo.indexOps(StudyDay.class).createIndex(new Index().on("userId", Direction.ASC).on("day", Direction.ASC)
                .unique().named("user_day_unique"));

        for (String c : new String[] {"likes", "bookmarks"}) {
            var ops = mongo.indexOps(c);
            ops.createIndex(new Index().on("userId", Direction.ASC).on("deckId", Direction.ASC).unique()
                    .named("user_deck_unique"));
            ops.createIndex(new Index().on("deckId", Direction.ASC).named("deck"));
        }
        mongo.indexOps("bookmarks").createIndex(new Index().on("userId", Direction.ASC)
                .on("createdAt", Direction.DESC).named("user_recent"));
        var views = mongo.indexOps("deckViews");
        views.createIndex(new Index().on("createdAt", Direction.ASC).expire(Duration.ofDays(2)).named("expire_ttl"));
        views.createIndex(new Index().on("deckId", Direction.ASC).named("deck"));
        var reports = mongo.indexOps(Report.class);
        // One open report per person per deck; once it's closed they can report again.
        reports.createIndex(new Index().on("deckId", Direction.ASC).on("reporterId", Direction.ASC).unique()
                .partial(PartialIndexFilter.of(where("status").is("OPEN"))).named("open_per_reporter"));
        reports.createIndex(new Index().on("status", Direction.ASC).on("createdAt", Direction.DESC)
                .named("status_recent"));
        reports.createIndex(new Index().on("reporterId", Direction.ASC).named("reporter"));

        var tokens = mongo.indexOps(ApiToken.class);
        tokens.createIndex(new Index().on("tokenHash", Direction.ASC).unique().named("tokenHash_unique"));
        tokens.createIndex(new Index().on("userId", Direction.ASC).on("createdAt", Direction.DESC).named("user_recent"));

        var sessions = mongo.indexOps(MongoSessionRepository.COLLECTION);
        sessions.createIndex(new Index().on("expireAt", Direction.ASC).expire(Duration.ZERO).named("expire_ttl"));
        sessions.createIndex(new Index().on("principal", Direction.ASC).named("principal"));
    }
}
