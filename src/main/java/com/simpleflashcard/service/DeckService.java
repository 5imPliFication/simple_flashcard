package com.simpleflashcard.service;

import com.simpleflashcard.model.Deck;
import com.simpleflashcard.model.DeckProgress;
import com.simpleflashcard.model.Visibility;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.bson.types.ObjectId;

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Collation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.dto.PageResponse;
import com.simpleflashcard.dto.DeckDtos.BulkResult;
import com.simpleflashcard.dto.DeckDtos.CardInput;
import com.simpleflashcard.dto.DeckDtos.DeckInput;
import com.simpleflashcard.dto.DeckDtos.DeckSummary;
import com.simpleflashcard.dto.DeckDtos.DeckView;
import com.simpleflashcard.dto.DeckDtos.ExportCard;
import com.simpleflashcard.dto.DeckDtos.ExportDeck;
import com.simpleflashcard.dto.DeckDtos.ExportResponse;
import com.simpleflashcard.dto.DeckDtos.ProgressView;
import com.simpleflashcard.model.StudySession;
import com.simpleflashcard.model.User;

@Service
public class DeckService {

    /** Keeps a deck comfortably under MongoDB's 16 MB document limit. */
    static final int MAX_TOTAL_CHARS = 1_000_000;
    public static final int PREVIEW_CARDS = 4;
    private static final int MAX_EXPORT = 2000;
    private static final Pattern CARD_ID = Pattern.compile("^[A-Za-z0-9_-]{1,32}$");
    private static final Pattern TAG = Pattern.compile("^[\\p{L}\\p{N}][\\p{L}\\p{N}-]{0,29}$");
    public static final Pattern REGEX_SPECIALS = Pattern.compile("[.*+?^${}()|\\[\\]\\\\/]");
    private static final String ALPHABET = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final MongoTemplate mongo;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();

    public DeckService(MongoTemplate mongo, ApplicationEventPublisher events) {
        this.mongo = mongo;
        this.events = events;
    }

    // ---------- reads ----------

    public PageResponse<DeckSummary> listMine(User user, String q, String sort, String visibility, int page, int size) {
        Criteria criteria = where("ownerId").is(user.getId());
        String needle = q == null ? "" : q.strip();
        if (!needle.isEmpty()) {
            needle = needle.length() > 100 ? needle.substring(0, 100) : needle;
            String rx = REGEX_SPECIALS.matcher(needle).replaceAll("\\\\$0");
            criteria = new Criteria().andOperator(criteria, new Criteria().orOperator(
                    where("title").regex(rx, "i"),
                    where("description").regex(rx, "i"),
                    where("tags").is(needle.toLowerCase(Locale.ROOT))));
        }
        if (visibility != null && !visibility.isBlank()) {
            try {
                Visibility filter = Visibility.valueOf(visibility.strip().toUpperCase(Locale.ROOT));
                criteria = new Criteria().andOperator(criteria, where("visibility").is(filter));
            } catch (IllegalArgumentException ignored) {
                // Unknown values mean "all", the same as leaving the filter out.
            }
        }
        Query query = new Query(criteria).with(sortFor(sort)).skip((long) page * size).limit(size);
        if ("title".equals(sort)) {
            query.collation(Collation.of(Locale.ENGLISH).strength(Collation.ComparisonLevel.secondary()));
        }
        query.fields().slice("cards", PREVIEW_CARDS);

        List<Deck> decks = mongo.find(query, Deck.class);
        long total = mongo.count(new Query(criteria), Deck.class);
        Map<String, DeckProgress> progress = progressFor(user, decks.stream().map(Deck::getId).toList());

        List<DeckSummary> items = decks.stream()
                .map(d -> summary(d, ProgressView.of(progress.get(d.getId())))).toList();
        return PageResponse.of(items, page, size, total);
    }

    /** Someone's public decks, for their profile page. Newest first. */
    public PageResponse<DeckSummary> listPublic(String ownerId, int page, int size) {
        Criteria criteria = publicOf(ownerId);
        Query query = new Query(criteria).with(Sort.by(Sort.Direction.DESC, "updatedAt").and(Sort.by(Sort.Direction.DESC, "id")))
                .skip((long) page * size).limit(size);
        query.fields().slice("cards", PREVIEW_CARDS);
        List<DeckSummary> items = mongo.find(query, Deck.class).stream().map(d -> summary(d, null)).toList();
        return PageResponse.of(items, page, size, mongo.count(new Query(criteria), Deck.class));
    }

    public long countPublic(String ownerId) {
        return mongo.count(new Query(publicOf(ownerId)), Deck.class);
    }

    private static Criteria publicOf(String ownerId) {
        return where("ownerId").is(ownerId).and("visibility").is(Visibility.PUBLIC).and("moderation.hidden").ne(true);
    }

    /** {@code viewer} is null for guests. */
    public DeckView get(User viewer, String id) {
        Deck deck = readable(viewer, id);
        DeckProgress progress = viewer == null ? null : progressFor(viewer, List.of(deck.getId())).get(deck.getId());
        return view(deck, viewer, progress);
    }

    /** The deck a share link points at: public and not hidden, or the viewer's own. */
    public Deck byShareId(User viewer, String shareId) {
        Deck deck = shareId != null && shareId.matches("^[A-Za-z0-9]{1,20}$")
                ? mongo.findOne(query(where("shareId").is(shareId)), Deck.class) : null;
        if (deck == null || !(deck.isPubliclyVisible() || (viewer != null && deck.isOwnedBy(viewer.getId())))) {
            throw ApiException.notFound("Deck");
        }
        return deck;
    }

    /** Decks by id for lists (bookmarks), with only the first few cards loaded. Unreadable ones are skipped. */
    public Map<String, DeckSummary> summaries(User viewer, Collection<String> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Query q = query(where("id").in(ids));
        q.fields().slice("cards", PREVIEW_CARDS);
        Map<String, DeckProgress> progress = progressFor(viewer, List.copyOf(ids));
        return mongo.find(q, Deck.class).stream()
                .filter(d -> d.isOwnedBy(viewer.getId()) || d.isPubliclyVisible())
                .collect(Collectors.toMap(Deck::getId, d -> summary(d, ProgressView.of(progress.get(d.getId())))));
    }

    public ExportResponse export(User user) {
        Query query = query(where("ownerId").is(user.getId())).with(Sort.by(Sort.Direction.DESC, "updatedAt"))
                .limit(MAX_EXPORT);
        List<ExportDeck> decks = mongo.find(query, Deck.class).stream()
                .map(d -> new ExportDeck(d.getTitle(), d.getDescription(), d.getTags(),
                        d.getCards().stream().map(c -> new ExportCard(c.term(), c.definition())).toList()))
                .toList();
        return new ExportResponse("simple-flashcard", 1, Instant.now(), decks);
    }

    // ---------- writes ----------

    public DeckView create(User user, DeckInput input) {
        Deck deck = mongo.insert(newDeck(user, input));
        return view(deck, user, null);
    }

    public BulkResult createMany(User user, List<DeckInput> inputs) {
        List<Deck> decks = inputs.stream().map(in -> newDeck(user, in)).toList();
        Collection<Deck> saved = mongo.insertAll(decks);
        return new BulkResult(saved.size(), saved.stream().map(Deck::getId).toList());
    }

    public DeckView update(User user, String id, DeckInput input) {
        Deck deck = owned(user, id);
        Set<String> oldCardIds = deck.getCards().stream().map(Deck.Card::id).collect(Collectors.toSet());
        if (input.version() == null) {
            throw ApiException.badRequest("version-required", "Send the deck's current version.");
        }
        if (!input.version().equals(deck.getVersion())) {
            throw new ApiException(HttpStatus.CONFLICT, "version-conflict",
                    "This deck was changed somewhere else. Reload to get the latest version.",
                    Map.of("currentVersion", deck.getVersion()));
        }
        apply(deck, input);
        deck.setUpdatedAt(Instant.now());
        // save() checks @Version again, so two simultaneous saves can't both win.
        Deck saved = mongo.save(deck);
        pruneCardStats(saved, oldCardIds);
        return view(saved, user, progressFor(user, List.of(id)).get(id));
    }

    public void delete(User user, String id) {
        Deck deck = owned(user, id);
        mongo.remove(query(where("id").is(deck.getId())), Deck.class);
        removeStudyData(List.of(deck.getId()));
    }

    /** A private copy in the user's own decks. Copying someone else's deck counts towards its "copies". */
    public DeckView copy(User user, String id) {
        Deck source = readable(user, id);
        boolean own = source.isOwnedBy(user.getId());
        Instant now = Instant.now();
        Deck copy = new Deck();
        copy.setOwnerId(user.getId());
        copy.setOwner(new Deck.Owner(user.getHandle(), user.getName(), user.getAvatarUrl()));
        copy.setShareId(randomShareId());
        copy.setVisibility(Visibility.PRIVATE);
        String title = own ? source.getTitle() + " (copy)" : source.getTitle();
        copy.setTitle(title.length() > 120 ? title.substring(0, 120) : title);
        copy.setDescription(source.getDescription());
        copy.setTags(new ArrayList<>(source.getTags()));
        copy.setCards(new ArrayList<>(source.getCards()));
        copy.setCardCount(source.getCardCount());
        copy.setCreatedAt(now);
        copy.setUpdatedAt(now);
        if (!own) {
            copy.setCopiedFrom(new Deck.CopiedFrom(source.getId(), source.getShareId(), source.getOwner().handle()));
            bumpStat(source.getId(), "stats.copies", 1);
        }
        return view(mongo.insert(copy), user, null);
    }

    /**
     * Counters and moderation flags go straight to the collection: MongoTemplate.update*(…, Deck.class) would
     * bump the deck's @Version and make the owner's next edit fail with a conflict.
     */
    public void bumpStat(String deckId, String field, int delta) {
        if (delta != 0 && ObjectId.isValid(deckId)) {
            mongo.getCollection("decks").updateOne(Filters.eq("_id", new ObjectId(deckId)), Updates.inc(field, delta));
        }
    }

    public void setRaw(String deckId, String field, Object value) {
        mongo.getCollection("decks").updateOne(Filters.eq("_id", new ObjectId(deckId)), Updates.set(field, value));
    }

    /** For account deletion: the user's decks, and everyone's progress and study sessions on them. */
    public void deleteAllOwnedBy(User user) {
        Query owned = query(where("ownerId").is(user.getId()));
        owned.fields().include("id");
        List<String> ids = mongo.find(owned, Deck.class).stream().map(Deck::getId).toList();
        mongo.remove(query(where("ownerId").is(user.getId())), Deck.class);
        removeStudyData(ids);
    }

    private void removeStudyData(List<String> deckIds) {
        if (deckIds.isEmpty()) {
            return;
        }
        mongo.remove(query(where("deckId").in(deckIds)), DeckProgress.class);
        mongo.remove(query(where("deckId").in(deckIds)), StudySession.class);
        events.publishEvent(new DecksDeleted(deckIds));
    }

    /** Lets other features (likes, bookmarks, reports, views) clean up after deleted decks. */
    public record DecksDeleted(List<String> deckIds) {
    }

    /** Drops per-card stats and stars for cards that were removed from the deck, so "known" counts stay right. */
    private void pruneCardStats(Deck deck, Set<String> oldCardIds) {
        Set<String> removed = new HashSet<>(oldCardIds);
        deck.getCards().forEach(c -> removed.remove(c.id()));
        if (removed.isEmpty()) {
            return;
        }
        Update update = new Update();
        removed.forEach(cardId -> update.unset("cards." + cardId));
        update.pullAll("starred", removed.toArray());
        mongo.updateMulti(query(where("deckId").is(deck.getId())), update, DeckProgress.class);
    }

    // ---------- helpers ----------

    /**
     * Owner, or anyone (guests too, as null) if the deck is public and not hidden by moderation.
     * Admins can also open hidden public decks, to review reports. Otherwise 404, never 403.
     */
    public Deck readable(User viewer, String id) {
        Deck deck = findById(id);
        boolean owner = viewer != null && deck.isOwnedBy(viewer.getId());
        boolean admin = viewer != null && viewer.getRole() == User.Role.ADMIN && deck.getVisibility() == Visibility.PUBLIC;
        if (owner || deck.isPubliclyVisible() || admin) {
            return deck;
        }
        throw ApiException.notFound("Deck");
    }

    private Deck owned(User user, String id) {
        Deck deck = findById(id);
        if (!deck.isOwnedBy(user.getId())) {
            throw ApiException.notFound("Deck");
        }
        return deck;
    }

    private Deck findById(String id) {
        Deck deck = ObjectId.isValid(id) ? mongo.findById(id, Deck.class) : null;
        if (deck == null) {
            throw ApiException.notFound("Deck");
        }
        return deck;
    }

    private Map<String, DeckProgress> progressFor(User user, List<String> deckIds) {
        if (deckIds.isEmpty()) {
            return Map.of();
        }
        return mongo.find(query(where("userId").is(user.getId()).and("deckId").in(deckIds)), DeckProgress.class)
                .stream().collect(Collectors.toMap(DeckProgress::getDeckId, Function.identity()));
    }

    private Deck newDeck(User user, DeckInput input) {
        Instant now = Instant.now();
        Deck deck = new Deck();
        deck.setOwnerId(user.getId());
        deck.setOwner(new Deck.Owner(user.getHandle(), user.getName(), user.getAvatarUrl()));
        deck.setVisibility(user.getSettings().defaultVisibility());
        deck.setShareId(randomShareId());
        deck.setCreatedAt(now);
        deck.setUpdatedAt(now);
        apply(deck, input);
        return deck;
    }

    private void apply(Deck deck, DeckInput input) {
        deck.setTitle(input.title().strip());
        deck.setDescription(input.description() == null ? "" : input.description().strip());
        deck.setTags(normalizeTags(input.tags()));
        List<Deck.Card> cards = normalizeCards(input.cards());
        deck.setCards(cards);
        deck.setCardCount(cards.size());
        if (input.visibility() != null) {
            deck.setVisibility(input.visibility());
        }
        if (deck.getVisibility() == Visibility.PUBLIC && deck.getPublishedAt() == null) {
            deck.setPublishedAt(Instant.now());
        }
    }

    private static List<String> normalizeTags(List<String> raw) {
        if (raw == null) {
            return new ArrayList<>();
        }
        Set<String> tags = new LinkedHashSet<>();
        for (String r : raw) {
            String tag = r.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", "-");
            if (tag.isEmpty()) {
                continue;
            }
            if (!TAG.matcher(tag).matches()) {
                throw ApiException.badRequest("invalid-tag",
                        "Tags can use letters, numbers and dashes (up to 30 characters): \"" + r.strip() + "\"");
            }
            tags.add(tag);
        }
        return new ArrayList<>(tags);
    }

    private List<Deck.Card> normalizeCards(List<CardInput> raw) {
        List<Deck.Card> cards = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        long chars = 0;
        for (CardInput in : raw) {
            String term = in.term() == null ? "" : in.term().strip();
            String definition = in.definition() == null ? "" : in.definition().strip();
            if (term.isEmpty() && definition.isEmpty()) {
                continue;
            }
            String id = in.id() != null && CARD_ID.matcher(in.id()).matches() && ids.add(in.id())
                    ? in.id() : newCardId(ids);
            chars += term.length() + definition.length();
            cards.add(new Deck.Card(id, term, definition));
        }
        if (cards.isEmpty()) {
            throw ApiException.badRequest("no-cards", "Add at least one card.");
        }
        if (chars > MAX_TOTAL_CHARS) {
            throw ApiException.badRequest("deck-too-large", "This deck has too much text. Split it into smaller decks.");
        }
        return cards;
    }

    private String newCardId(Set<String> taken) {
        String id;
        do {
            id = randomString(10);
        } while (!taken.add(id));
        return id;
    }

    private String randomShareId() {
        return randomString(10);
    }

    private String randomString(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    private static Sort sortFor(String sort) {
        Sort primary = switch (sort == null ? "" : sort) {
            case "title" -> Sort.by(Sort.Direction.ASC, "title");
            case "created" -> Sort.by(Sort.Direction.DESC, "createdAt");
            default -> Sort.by(Sort.Direction.DESC, "updatedAt");
        };
        return primary.and(Sort.by(Sort.Direction.DESC, "id")); // stable order across pages
    }

    /** For lists where the viewer's own progress isn't shown (profiles, explore): pass null. */
    public static DeckSummary summary(Deck d, ProgressView progress) {
        return new DeckSummary(d.getId(), d.getTitle(), d.getDescription(), d.getTags(), d.getVisibility(),
                d.getCardCount(), d.getCards().stream().map(Deck.Card::term).toList(),
                progress == null ? null : progress.bestTestPct(),
                progress == null ? null : Math.min(progress.known(), d.getCardCount()),
                d.getOwner() == null ? null : d.getOwner().handle(),
                d.getStats() == null ? 0 : d.getStats().likes(),
                d.getUpdatedAt());
    }

    private static DeckView view(Deck d, User viewer, DeckProgress progress) {
        return new DeckView(d.getId(), d.getTitle(), d.getDescription(), d.getTags(), d.getVisibility(),
                d.getShareId(), d.getCards(), d.getCardCount(), d.getOwner(), d.getStats(), d.getVersion(),
                d.getCreatedAt(), d.getUpdatedAt(), viewer != null && d.isOwnedBy(viewer.getId()),
                ProgressView.of(progress), d.getModeration() != null && d.getModeration().hidden(),
                d.getCopiedFrom(), null, null);
    }
}
