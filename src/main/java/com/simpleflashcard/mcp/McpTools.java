package com.simpleflashcard.mcp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import com.simpleflashcard.config.AppProperties;
import com.simpleflashcard.dto.DeckDtos.CardInput;
import com.simpleflashcard.dto.DeckDtos.DeckInput;
import com.simpleflashcard.dto.DeckDtos.DeckView;
import com.simpleflashcard.dto.StudyDtos.Answer;
import com.simpleflashcard.dto.StudyDtos.AnswersRequest;
import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.model.Deck;
import com.simpleflashcard.model.DeckProgress.CardStat;
import com.simpleflashcard.model.User;
import com.simpleflashcard.model.Visibility;
import com.simpleflashcard.service.DeckService;
import com.simpleflashcard.service.ExploreService;
import com.simpleflashcard.service.StudyService;

/**
 * The tools an AI assistant can call over MCP. Each one goes through the same services, ownership checks and
 * validation as the REST API, acting as the user the access token belongs to.
 */
@Component
public class McpTools {

    /** A tool's MCP definition plus what it does. The handler returns any JSON-serializable value. */
    public record Tool(String name, String title, String description, Map<String, Object> inputSchema,
            Map<String, Object> annotations, BiFunction<User, Map<String, Object>, Object> handler) {

        public Map<String, Object> definition() {
            return Map.of("name", name, "title", title, "description", description, "inputSchema", inputSchema,
                    "annotations", annotations);
        }
    }

    // ---------- arguments ----------

    record DeckRef(String deckId) {
    }

    record ListArgs(String query, String sort, String visibility, Integer page, Integer size) {
    }

    record NewCard(String term, String definition) {
    }

    record CreateArgs(String title, String description, List<String> tags, List<NewCard> cards, String visibility) {
    }

    record UpdateArgs(String deckId, String title, String description, List<String> tags, String visibility,
            List<CardInput> cards) {
    }

    record AddCardsArgs(String deckId, List<NewCard> cards) {
    }

    record SearchArgs(String query, String tag, String sort, String length, Integer page, Integer size) {
    }

    record AnswersArgs(String deckId, List<Answer> answers) {
    }

    record RecentArgs(Integer limit) {
    }

    // ---------- results ----------

    record CardOut(String id, String term, String definition) {
    }

    record DeckOut(String id, String title, String description, List<String> tags, Visibility visibility,
            int cardCount, String ownerHandle, boolean mine, long version, String shareUrl, Instant updatedAt,
            Integer bestTestPct, List<CardOut> cards) {
    }

    record CardProgress(String id, String term, String definition, String state, int correct, int wrong) {
    }

    private final DeckService decks;
    private final StudyService study;
    private final ExploreService explore;
    private final ObjectMapper json;
    private final Validator validator;
    private final String baseUrl;
    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public McpTools(DeckService decks, StudyService study, ExploreService explore, ObjectMapper json,
            Validator validator, AppProperties props) {
        this.decks = decks;
        this.study = study;
        this.explore = explore;
        this.json = json;
        this.validator = validator;
        this.baseUrl = props.baseUrlWithoutSlash();
        register();
    }

    public List<Map<String, Object>> definitions() {
        return tools.values().stream().map(Tool::definition).toList();
    }

    public Tool find(String name) {
        return tools.get(name);
    }

    private void register() {
        Map<String, Object> deckId = str("The deck's id.");
        Map<String, Object> newCards = array(obj(Map.of("term", str("Front of the card."),
                "definition", str("Back of the card.")), List.of("term", "definition")));

        add("list_my_decks", "List my decks",
                "Lists the user's own decks, newest first, with a preview of the first few terms and their best test score.",
                obj(Map.of("query", str("Matches title, description, or an exact tag."),
                        "sort", enumOf("updated", "created", "title"),
                        "visibility", enumOf("PUBLIC", "PRIVATE"),
                        "page", integer("Zero-based page number."),
                        "size", integer("Decks per page, 1 to 50 (default 20).")), List.of()),
                READ_ONLY, (user, a) -> {
                    ListArgs in = args(a, ListArgs.class);
                    return decks.listMine(user, in.query(), in.sort(), in.visibility(), page(in.page()), size(in.size()));
                });

        add("get_deck", "Get a deck",
                "Gets one deck with all its cards. Works for the user's own decks and for public decks. "
                        + "Card ids are needed for update_deck and record_answers.",
                obj(Map.of("deckId", deckId), List.of("deckId")),
                READ_ONLY, (user, a) -> out(decks.get(user, args(a, DeckRef.class).deckId())));

        add("create_deck", "Create a deck",
                "Creates a new deck owned by the user. Visibility defaults to the user's setting (usually private).",
                obj(Map.of("title", str("Up to 120 characters."),
                        "description", str("Up to 300 characters."),
                        "tags", array(str("Letters, numbers and dashes, up to 30 characters. At most 10 tags.")),
                        "visibility", enumOf("PRIVATE", "PUBLIC"),
                        "cards", newCards), List.of("title", "cards")),
                WRITE, (user, a) -> {
                    CreateArgs in = args(a, CreateArgs.class);
                    return out(decks.create(user, valid(new DeckInput(in.title(), in.description(), in.tags(),
                            toInputs(in.cards()), visibility(in.visibility()), null))));
                });

        add("update_deck", "Update a deck",
                "Changes a deck the user owns. Only the fields you pass change. Passing cards replaces ALL cards: "
                        + "keep each existing card's id so its study progress is kept; cards without an id are new. "
                        + "To only append cards, use add_cards.",
                obj(Map.of("deckId", deckId,
                        "title", str("Up to 120 characters."),
                        "description", str("Up to 300 characters."),
                        "tags", array(str("Replaces all tags.")),
                        "visibility", enumOf("PRIVATE", "PUBLIC"),
                        "cards", array(obj(Map.of("id", str("Existing card id; leave out for a new card."),
                                "term", str("Front of the card."), "definition", str("Back of the card.")),
                                List.of("term", "definition")))), List.of("deckId")),
                EDIT, (user, a) -> {
                    UpdateArgs in = args(a, UpdateArgs.class);
                    DeckView cur = decks.get(user, in.deckId());
                    if (!cur.mine()) {
                        throw ApiException.notFound("Deck");
                    }
                    List<CardInput> cards = in.cards() != null ? in.cards()
                            : cur.cards().stream().map(c -> new CardInput(c.id(), c.term(), c.definition())).toList();
                    return out(decks.update(user, cur.id(), valid(new DeckInput(
                            in.title() != null ? in.title() : cur.title(),
                            in.description() != null ? in.description() : cur.description(),
                            in.tags() != null ? in.tags() : cur.tags(),
                            cards, visibility(in.visibility()), cur.version()))));
                });

        add("add_cards", "Add cards to a deck",
                "Appends cards to the end of a deck the user owns. Existing cards and their progress are kept.",
                obj(Map.of("deckId", deckId, "cards", newCards), List.of("deckId", "cards")),
                EDIT, (user, a) -> {
                    AddCardsArgs in = args(a, AddCardsArgs.class);
                    DeckView cur = decks.get(user, in.deckId());
                    if (!cur.mine()) {
                        throw ApiException.notFound("Deck");
                    }
                    List<CardInput> cards = new ArrayList<>(
                            cur.cards().stream().map(c -> new CardInput(c.id(), c.term(), c.definition())).toList());
                    cards.addAll(toInputs(in.cards()));
                    return out(decks.update(user, cur.id(), valid(new DeckInput(cur.title(), cur.description(),
                            cur.tags(), cards, null, cur.version()))));
                });

        add("delete_deck", "Delete a deck",
                "Permanently deletes a deck the user owns, with everyone's study progress on it. Can't be undone.",
                obj(Map.of("deckId", deckId), List.of("deckId")),
                DESTRUCTIVE, (user, a) -> {
                    String id = args(a, DeckRef.class).deckId();
                    decks.delete(user, id);
                    return Map.of("deleted", id);
                });

        add("copy_deck", "Copy a deck",
                "Makes a private copy of a deck (the user's own or a public one) in the user's decks.",
                obj(Map.of("deckId", deckId), List.of("deckId")),
                WRITE, (user, a) -> out(decks.copy(user, args(a, DeckRef.class).deckId())));

        add("search_public_decks", "Search public decks",
                "Searches decks other people have made public (the Explore page).",
                obj(Map.of("query", str("Words in the title, description, tags or cards, or @handle."),
                        "tag", str("Only decks with this exact tag."),
                        "sort", enumOf("relevant", "popular", "new"),
                        "length", enumOf("any", "short", "medium", "long"),
                        "page", integer("Zero-based page number."),
                        "size", integer("Decks per page, 1 to 50 (default 20).")), List.of()),
                READ_ONLY, (user, a) -> {
                    SearchArgs in = args(a, SearchArgs.class);
                    return explore.search(new ExploreService.Search(in.query(), in.tag(),
                            parse(ExploreService.Order.class, in.sort(), "relevant"),
                            parse(ExploreService.Length.class, in.length(), "any")),
                            Math.min(page(in.page()), 500), size(in.size()));
                });

        add("get_card_progress", "Get card progress",
                "How well the user knows each card of a deck: state is known, learning, weak or new, with answer counts. "
                        + "Use it to pick cards to quiz the user on.",
                obj(Map.of("deckId", deckId), List.of("deckId")),
                READ_ONLY, (user, a) -> {
                    DeckView d = decks.get(user, args(a, DeckRef.class).deckId());
                    Map<String, CardStat> stats = d.progress() == null ? Map.of() : d.progress().cards();
                    return Map.of("deckId", d.id(), "title", d.title(),
                            "bestTestPct", d.progress() == null || d.progress().bestTestPct() == null
                                    ? "none" : d.progress().bestTestPct(),
                            "cards", d.cards().stream().map(c -> progress(c, stats.get(c.id()))).toList());
                });

        add("record_answers", "Record quiz answers",
                "Records whether the user got cards right, after quizzing them in the conversation. "
                        + "Updates per-card progress and today's streak, like answering in the app's Learn mode.",
                obj(Map.of("deckId", deckId,
                        "answers", array(obj(Map.of("cardId", str("Card id from get_deck."),
                                "correct", Map.of("type", "boolean")), List.of("cardId", "correct")))),
                        List.of("deckId", "answers")),
                WRITE, (user, a) -> {
                    AnswersArgs in = args(a, AnswersArgs.class);
                    var p = study.recordAnswers(user, in.deckId(),
                            valid(new AnswersRequest(in.answers())).answers());
                    return Map.of("known", p.known(), "weak", p.weak(), "recorded", in.answers().size());
                });

        add("get_study_stats", "Get study stats",
                "The user's daily streak, longest streak, cards studied today and in total, and recent active days.",
                obj(Map.of(), List.of()),
                READ_ONLY, (user, a) -> study.stats(user));

        add("list_unfinished_sessions", "List unfinished study sessions",
                "Flashcard and learn sessions the user started in the app and hasn't finished, most recent first.",
                obj(Map.of("limit", integer("1 to 20 (default 5).")), List.of()),
                READ_ONLY, (user, a) -> {
                    Integer limit = args(a, RecentArgs.class).limit();
                    return study.recent(user, Math.clamp(limit == null ? 5 : limit, 1, 20));
                });
    }

    // ---------- helpers ----------

    private static final Map<String, Object> READ_ONLY = Map.of("readOnlyHint", true, "openWorldHint", false);
    private static final Map<String, Object> WRITE = Map.of("readOnlyHint", false, "destructiveHint", false,
            "idempotentHint", false, "openWorldHint", false);
    /** Replaces deck content, so the old content is gone. */
    private static final Map<String, Object> EDIT = Map.of("readOnlyHint", false, "destructiveHint", true,
            "idempotentHint", false, "openWorldHint", false);
    private static final Map<String, Object> DESTRUCTIVE = Map.of("readOnlyHint", false, "destructiveHint", true,
            "idempotentHint", true, "openWorldHint", false);

    private void add(String name, String title, String description, Map<String, Object> schema,
            Map<String, Object> annotations, BiFunction<User, Map<String, Object>, Object> handler) {
        tools.put(name, new Tool(name, title, description, schema, annotations, handler));
    }

    private static Map<String, Object> obj(Map<String, Object> properties, List<String> required) {
        return Map.of("type", "object", "properties", properties, "required", required);
    }

    private static Map<String, Object> str(String description) {
        return Map.of("type", "string", "description", description);
    }

    private static Map<String, Object> integer(String description) {
        return Map.of("type", "integer", "description", description);
    }

    private static Map<String, Object> enumOf(String... values) {
        return Map.of("type", "string", "enum", List.of(values));
    }

    private static Map<String, Object> array(Map<String, Object> items) {
        return Map.of("type", "array", "items", items);
    }

    private <T> T args(Map<String, Object> raw, Class<T> type) {
        return json.convertValue(raw == null ? Map.of() : raw, type);
    }

    private <T> T valid(T value) {
        Set<ConstraintViolation<T>> errors = validator.validate(value);
        if (!errors.isEmpty()) {
            ConstraintViolation<T> first = errors.iterator().next();
            throw ApiException.badRequest("invalid", first.getPropertyPath() + " " + first.getMessage());
        }
        return value;
    }

    private static List<CardInput> toInputs(List<NewCard> cards) {
        if (cards == null || cards.isEmpty()) {
            throw ApiException.badRequest("no-cards", "Add at least one card.");
        }
        return cards.stream().map(c -> new CardInput(null, c.term(), c.definition())).toList();
    }

    private static Visibility visibility(String raw) {
        return raw == null || raw.isBlank() ? null : parse(Visibility.class, raw, null);
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String raw, String fallback) {
        String value = raw == null || raw.isBlank() ? fallback : raw;
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw ApiException.badRequest("invalid", "Unknown value: " + raw);
        }
    }

    private static int page(Integer page) {
        return Math.clamp(page == null ? 0 : page, 0, 10_000);
    }

    private static int size(Integer size) {
        return Math.clamp(size == null ? 20 : size, 1, 50);
    }

    private DeckOut out(DeckView d) {
        return new DeckOut(d.id(), d.title(), d.description(), d.tags(), d.visibility(), d.cardCount(),
                d.owner() == null ? null : d.owner().handle(), d.mine(), d.version() == null ? 0 : d.version(),
                baseUrl + "/d/" + d.shareId(), d.updatedAt(),
                d.progress() == null ? null : d.progress().bestTestPct(),
                d.cards().stream().map(c -> new CardOut(c.id(), c.term(), c.definition())).toList());
    }

    /** Same rules as the frontend's cardState() and DeckProgress.CardStat. */
    private static CardProgress progress(Deck.Card c, CardStat s) {
        String state = s == null || (s.correct() == 0 && s.wrong() == 0) ? "new"
                : s.known() ? "known" : s.weak() ? "weak" : "learning";
        return new CardProgress(c.id(), c.term(), c.definition(), state,
                s == null ? 0 : s.correct(), s == null ? 0 : s.wrong());
    }
}
