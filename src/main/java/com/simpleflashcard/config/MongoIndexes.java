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

import com.simpleflashcard.deck.Deck;
import com.simpleflashcard.deck.DeckProgress;
import com.simpleflashcard.session.MongoSessionRepository;
import com.simpleflashcard.study.StudyDay;
import com.simpleflashcard.study.StudySession;
import com.simpleflashcard.user.User;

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

        var sessions = mongo.indexOps(MongoSessionRepository.COLLECTION);
        sessions.createIndex(new Index().on("expireAt", Direction.ASC).expire(Duration.ZERO).named("expire_ttl"));
        sessions.createIndex(new Index().on("principal", Direction.ASC).named("principal"));
    }
}
