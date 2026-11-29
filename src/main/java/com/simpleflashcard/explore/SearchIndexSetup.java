package com.simpleflashcard.explore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import com.simpleflashcard.config.AppProperties;

/**
 * With {@code app.search.atlas} on, makes sure the Atlas Search index exists (definition in
 * resources/atlas/decks_search.json). If the cluster won't let the app create it, it logs how to do it by hand;
 * Explore keeps working meanwhile, just without text results until the index is built.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE) // after MongoIndexes has created the collection
public class SearchIndexSetup implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SearchIndexSetup.class);

    private final MongoTemplate mongo;
    private final AppProperties.Search config;

    public SearchIndexSetup(MongoTemplate mongo, AppProperties props) {
        this.mongo = mongo;
        this.config = props.search();
    }

    public static Document definition() {
        try {
            return Document.parse(new ClassPathResource("atlas/decks_search.json").getContentAsString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("atlas/decks_search.json is missing", e);
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        if (config == null || !config.atlas()) {
            return;
        }
        try {
            // Atlas won't index a collection that doesn't exist yet (a brand-new database).
            if (!mongo.collectionExists("decks")) {
                mongo.createCollection("decks");
            }
            MongoCollection<Document> decks = mongo.getCollection("decks");
            for (Document existing : decks.listSearchIndexes()) {
                if (config.index().equals(existing.getString("name"))) {
                    log.info("Atlas Search index '{}' found ({})", config.index(), existing.getString("status"));
                    return;
                }
            }
            decks.createSearchIndex(config.index(), definition());
            log.info("Created Atlas Search index '{}'. Atlas builds it in the background (usually under a minute).",
                    config.index());
        } catch (RuntimeException e) {
            log.warn("Couldn't check or create the Atlas Search index '{}': {}. Create it by hand, see docs/SETUP.md step 4.",
                    config.index(), e.getMessage());
        }
    }
}
