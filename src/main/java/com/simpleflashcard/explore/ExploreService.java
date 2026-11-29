package com.simpleflashcard.explore;

import static org.springframework.data.mongodb.core.query.Criteria.where;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mongodb.MongoCommandException;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import com.simpleflashcard.common.PageResponse;
import com.simpleflashcard.config.AppProperties;
import com.simpleflashcard.deck.Deck;
import com.simpleflashcard.deck.DeckDtos.DeckSummary;
import com.simpleflashcard.deck.DeckService;
import com.simpleflashcard.deck.Visibility;

/**
 * Finding public decks. With {@code app.search.atlas} on, text search goes through the Atlas Search index
 * (ranked, typo-tolerant, accent-insensitive: "ban" finds "BÁN"). Without it, plain MongoDB queries do an
 * exact, case-insensitive match. Browsing without text (popular/new, by tag, by size) never needs the index.
 */
@Service
public class ExploreService {

    public enum Order { RELEVANT, POPULAR, NEW }

    /** Deck length filter: under 20 cards, 20–50, over 50. */
    public enum Length {
        ANY(null, null), SHORT(null, 19), MEDIUM(20, 50), LONG(51, null);

        final Integer min;
        final Integer max;

        Length(Integer min, Integer max) {
            this.min = min;
            this.max = max;
        }
    }

    public record Search(String text, String tag, Order order, Length length) {
    }

    public record TagCount(String tag, long decks) {
    }

    private static final Duration TAGS_TTL = Duration.ofMinutes(5);
    private static final Logger log = LoggerFactory.getLogger(ExploreService.class);

    private final MongoTemplate mongo;
    private final AppProperties.Search config;
    private volatile List<TagCount> tagsCache = List.of();
    private volatile Instant tagsCachedAt = Instant.EPOCH;
    private volatile Instant warnedAt = Instant.EPOCH;

    public ExploreService(MongoTemplate mongo, AppProperties props) {
        this.mongo = mongo;
        this.config = props.search();
    }

    public boolean atlasEnabled() {
        return config != null && config.atlas();
    }

    public PageResponse<DeckSummary> search(Search s, int page, int size) {
        String text = s.text() == null ? "" : s.text().strip();
        text = text.length() > 100 ? text.substring(0, 100) : text;
        if (!text.isEmpty() && atlasEnabled()) {
            try {
                return atlas(text, s, page, size);
            } catch (MongoCommandException e) {
                // Typically the index is still building ("while in state INITIAL_SYNC") or was never created.
                // Plain search is worse, but far better than an error page.
                if (warnedAt.plus(Duration.ofMinutes(10)).isBefore(Instant.now())) {
                    warnedAt = Instant.now();
                    log.warn("Atlas Search query failed, using plain search for now: {}", e.getErrorMessage());
                }
            }
        }
        return plain(text, s, page, size);
    }

    // ---------- without the search index ----------

    private PageResponse<DeckSummary> plain(String text, Search s, int page, int size) {
        Criteria c = base(s);
        if (!text.isEmpty()) {
            String rx = DeckService.REGEX_SPECIALS.matcher(text).replaceAll("\\\\$0");
            String lower = text.toLowerCase(Locale.ROOT);
            c = c.andOperator(new Criteria().orOperator(
                    where("title").regex(rx, "i"),
                    where("description").regex(rx, "i"),
                    where("tags").is(lower.replaceAll("\\s+", "-")),
                    where("owner.handle").is(lower.replaceFirst("^@", "")),
                    where("cards.term").regex(rx, "i")));
        }
        Query q = new Query(c).with(sortFor(s.order() == Order.NEW ? Order.NEW : Order.POPULAR))
                .skip((long) page * size).limit(size);
        q.fields().slice("cards", DeckService.PREVIEW_CARDS);
        List<DeckSummary> items = mongo.find(q, Deck.class).stream().map(d -> DeckService.summary(d, null)).toList();
        return PageResponse.of(items, page, size, mongo.count(new Query(c), Deck.class));
    }

    private static Criteria base(Search s) {
        Criteria c = where("visibility").is(Visibility.PUBLIC).and("moderation.hidden").ne(true);
        if (s.tag() != null && !s.tag().isBlank()) {
            c = c.and("tags").is(s.tag().strip().toLowerCase(Locale.ROOT));
        }
        Length len = s.length() == null ? Length.ANY : s.length();
        if (len.min != null && len.max != null) {
            c = c.and("cardCount").gte(len.min).lte(len.max);
        } else if (len.min != null) {
            c = c.and("cardCount").gte(len.min);
        } else if (len.max != null) {
            c = c.and("cardCount").lte(len.max);
        }
        return c;
    }

    private static Sort sortFor(Order order) {
        Sort primary = order == Order.NEW
                ? Sort.by(Sort.Direction.DESC, "publishedAt")
                : Sort.by(Sort.Direction.DESC, "stats.likes", "stats.studies", "stats.views");
        return primary.and(Sort.by(Sort.Direction.DESC, "id"));
    }

    // ---------- with Atlas Search ----------

    private PageResponse<DeckSummary> atlas(String text, Search s, int page, int size) {
        boolean fuzzy = text.length() >= 4; // short (or CJK) queries would fuzzy-match far too much
        List<Document> should = List.of(
                textClause(text, "title", 6, fuzzy),
                textClause(text, "tags", 4, false),
                textClause(text, "owner.handle", 3, false),
                textClause(text, "description", 2, fuzzy),
                textClause(text, List.of("cards.term", "cards.definition"), 1, fuzzy));
        List<Document> filter = new ArrayList<>();
        filter.add(new Document("equals", new Document("path", "visibility").append("value", Visibility.PUBLIC.name())));
        if (s.tag() != null && !s.tag().isBlank()) {
            filter.add(new Document("equals", new Document("path", "tags")
                    .append("value", s.tag().strip().toLowerCase(Locale.ROOT))));
        }
        Length len = s.length() == null ? Length.ANY : s.length();
        if (len != Length.ANY) {
            Document range = new Document("path", "cardCount");
            if (len.min != null) {
                range.append("gte", len.min);
            }
            if (len.max != null) {
                range.append("lte", len.max);
            }
            filter.add(new Document("range", range));
        }
        Document compound = new Document("should", should).append("minimumShouldMatch", 1)
                .append("filter", filter)
                .append("mustNot", List.of(new Document("equals",
                        new Document("path", "moderation.hidden").append("value", true))));

        List<Document> pipeline = new ArrayList<>();
        pipeline.add(new Document("$search", new Document("index", config.index()).append("compound", compound)));
        if (s.order() == Order.POPULAR) {
            pipeline.add(new Document("$sort", new Document("stats.likes", -1).append("stats.studies", -1)
                    .append("stats.views", -1).append("_id", -1)));
        } else if (s.order() == Order.NEW) {
            pipeline.add(new Document("$sort", new Document("publishedAt", -1).append("_id", -1)));
        } // RELEVANT keeps the search score order
        pipeline.add(new Document("$facet", new Document()
                .append("items", List.of(
                        new Document("$skip", (long) page * size),
                        new Document("$limit", size),
                        new Document("$set", new Document("cards",
                                new Document("$slice", List.of("$cards", DeckService.PREVIEW_CARDS))))))
                .append("total", List.of(new Document("$count", "n")))));

        Document result = mongo.getCollection("decks").aggregate(pipeline).first();
        List<Document> docs = result == null ? List.of() : result.getList("items", Document.class);
        List<Document> totals = result == null ? List.of() : result.getList("total", Document.class);
        long total = totals.isEmpty() ? 0 : ((Number) totals.get(0).get("n")).longValue();
        List<DeckSummary> items = docs.stream()
                .map(d -> DeckService.summary(mongo.getConverter().read(Deck.class, d), null)).toList();
        return PageResponse.of(items, page, size, total);
    }

    private static Document textClause(String query, Object path, int boost, boolean fuzzy) {
        Document text = new Document("query", query).append("path", path)
                .append("score", new Document("boost", new Document("value", boost)));
        if (fuzzy) {
            text.append("fuzzy", new Document("maxEdits", 1).append("prefixLength", 1));
        }
        return new Document("text", text);
    }

    // ---------- tags ----------

    /** The most used tags on public decks. Cached for a few minutes: it's the same for everyone. */
    public List<TagCount> popularTags(int limit) {
        if (Instant.now().isAfter(tagsCachedAt.plus(TAGS_TTL))) {
            List<TagCount> fresh = new ArrayList<>();
            mongo.getCollection("decks").aggregate(List.of(
                    new Document("$match", new Document("visibility", Visibility.PUBLIC.name())
                            .append("moderation.hidden", new Document("$ne", true))),
                    new Document("$unwind", "$tags"),
                    new Document("$group", new Document("_id", "$tags").append("decks", new Document("$sum", 1))),
                    new Document("$sort", new Document("decks", -1).append("_id", 1)),
                    new Document("$limit", 50)))
                    .forEach(d -> fresh.add(new TagCount(d.getString("_id"), ((Number) d.get("decks")).longValue())));
            tagsCache = List.copyOf(fresh);
            tagsCachedAt = Instant.now();
        }
        return tagsCache.subList(0, Math.min(limit, tagsCache.size()));
    }

    /** For tests and after big imports. */
    public void forgetTags() {
        tagsCachedAt = Instant.EPOCH;
    }
}
