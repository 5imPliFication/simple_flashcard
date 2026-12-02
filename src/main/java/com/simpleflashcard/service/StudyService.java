package com.simpleflashcard.service;

import com.simpleflashcard.model.StudyDay;
import com.simpleflashcard.model.StudyMode;
import com.simpleflashcard.model.StudySession;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import org.bson.types.ObjectId;

import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.model.Deck;
import com.simpleflashcard.dto.DeckDtos.ProgressView;
import com.simpleflashcard.model.DeckProgress;
import com.simpleflashcard.dto.StudyDtos.Answer;
import com.simpleflashcard.dto.StudyDtos.DayCount;
import com.simpleflashcard.dto.StudyDtos.RecentSession;
import com.simpleflashcard.dto.StudyDtos.SessionSave;
import com.simpleflashcard.dto.StudyDtos.SessionView;
import com.simpleflashcard.dto.StudyDtos.StatsView;
import com.simpleflashcard.dto.StudyDtos.TestResultRequest;
import com.simpleflashcard.model.User;

@Service
public class StudyService {

    /** The activity grid shows 12 weeks. */
    static final int RECENT_DAYS = 84;
    /** Ten years of daily activity; plenty for streaks. */
    private static final int MAX_DAYS_READ = 3660;

    private final MongoTemplate mongo;
    private final DeckService decks;

    public StudyService(MongoTemplate mongo, DeckService decks) {
        this.mongo = mongo;
        this.decks = decks;
    }

    // ---------- resumable sessions ----------

    /** The unfinished session for this deck and mode, if any. */
    public Optional<SessionView> current(User user, String deckId, StudyMode mode) {
        Deck deck = decks.readable(user, deckId);
        StudySession session = find(user, deck.getId(), mode);
        return session == null || session.isFinished() ? Optional.empty() : Optional.of(view(session));
    }

    public SessionView save(User user, String deckId, StudyMode mode, SessionSave in) {
        Deck deck = decks.readable(user, deckId);
        Instant now = Instant.now();
        StudySession session = find(user, deck.getId(), mode);
        if (session == null || session.isFinished()) {
            session = session == null ? new StudySession() : session;
            session.setUserId(user.getId());
            session.setDeckId(deck.getId());
            session.setMode(mode);
            session.setStartedAt(now);
            // Popularity counter. Written to the raw collection: MongoTemplate.update*(…, Deck.class) would also
            // bump the deck's @Version and make the owner's next edit fail with a conflict.
            mongo.getCollection("decks").updateOne(Filters.eq("_id", new ObjectId(deck.getId())),
                    Updates.inc("stats.studies", 1L));
        }
        session.setState(in.state());
        session.setTotal(in.total());
        session.setDone(Math.min(in.done(), in.total()));
        session.setFinished(in.finished());
        session.setUpdatedAt(now);
        session.setCompletedAt(in.finished() ? now : null);
        session = mongo.save(session); // a race on the unique index surfaces as 409 "duplicate"

        List<Answer> answers = in.answers() == null ? List.of() : in.answers();
        Update progress = new Update();
        addAnswers(progress, deck, answers);
        mongo.upsert(progressQuery(user, deck), progress, DeckProgress.class);
        recordActivity(user, answers.size() + in.seen());
        return view(session);
    }

    public void discard(User user, String deckId, StudyMode mode) {
        Deck deck = decks.readable(user, deckId);
        mongo.remove(sessionQuery(user, deck.getId(), mode), StudySession.class);
    }

    /** Most recently touched unfinished sessions, skipping decks the user can no longer open. */
    public List<RecentSession> recent(User user, int limit) {
        Query q = query(where("userId").is(user.getId()).and("finished").is(false))
                .with(Sort.by(Sort.Direction.DESC, "updatedAt")).limit(limit * 2);
        List<StudySession> sessions = mongo.find(q, StudySession.class);
        if (sessions.isEmpty()) {
            return List.of();
        }
        Query deckQuery = query(where("id").in(sessions.stream().map(StudySession::getDeckId).distinct().toList()));
        deckQuery.fields().include("title", "ownerId", "visibility", "moderation");
        Map<String, Deck> byId = mongo.find(deckQuery, Deck.class).stream()
                .collect(Collectors.toMap(Deck::getId, Function.identity()));
        List<RecentSession> out = new ArrayList<>();
        for (StudySession s : sessions) {
            Deck d = byId.get(s.getDeckId());
            if (d != null && (d.isOwnedBy(user.getId()) || d.isPubliclyVisible()) && out.size() < limit) {
                out.add(new RecentSession(d.getId(), d.getTitle(), s.getMode().path(), s.getDone(), s.getTotal(),
                        s.getUpdatedAt()));
            }
        }
        return out;
    }

    public ProgressView recordAnswers(User user, String deckId, List<Answer> answers) {
        Deck deck = decks.readable(user, deckId);
        Update update = new Update();
        addAnswers(update, deck, answers);
        DeckProgress progress = mongo.findAndModify(progressQuery(user, deck), update,
                FindAndModifyOptions.options().upsert(true).returnNew(true), DeckProgress.class);
        recordActivity(user, answers.size());
        return ProgressView.of(progress);
    }

    /** Stars or unstars one card, so the user can come back to it later. */
    public ProgressView star(User user, String deckId, String cardId, boolean on) {
        Deck deck = decks.readable(user, deckId);
        if (deck.getCards().stream().noneMatch(c -> c.id().equals(cardId))) {
            throw ApiException.notFound("Card");
        }
        Update update = on ? new Update().addToSet("starred", cardId) : new Update().pull("starred", cardId);
        DeckProgress progress = mongo.findAndModify(progressQuery(user, deck), update,
                FindAndModifyOptions.options().upsert(true).returnNew(true), DeckProgress.class);
        return ProgressView.of(progress);
    }

    // ---------- tests ----------

    public ProgressView recordTest(User user, String deckId, TestResultRequest result) {
        if (result.correct() > result.total()) {
            throw ApiException.badRequest("invalid", "correct can't be more than total.");
        }
        Deck deck = decks.readable(user, deckId);
        int pct = (int) Math.round(100.0 * result.correct() / result.total());
        List<Answer> answers = result.answers() == null ? List.of() : result.answers();
        Update update = new Update().max("bestTestPct", pct).set("lastTestPct", pct).inc("testsTaken", 1);
        addAnswers(update, deck, answers);
        DeckProgress progress = mongo.findAndModify(progressQuery(user, deck), update,
                FindAndModifyOptions.options().upsert(true).returnNew(true), DeckProgress.class);
        recordActivity(user, answers.isEmpty() ? result.total() : answers.size());
        return ProgressView.of(progress);
    }

    // ---------- streaks ----------

    public StatsView stats(User user) {
        ZoneId zone = user.getSettings().zone();
        LocalDate today = LocalDate.now(zone);
        Query q = query(where("userId").is(user.getId())).with(Sort.by(Sort.Direction.DESC, "day")).limit(MAX_DAYS_READ);
        TreeMap<LocalDate, Integer> days = new TreeMap<>();
        for (StudyDay d : mongo.find(q, StudyDay.class)) {
            days.put(LocalDate.parse(d.getDay()), d.getCards());
        }

        // A streak is still alive today if you studied yesterday.
        int streak = 0;
        for (LocalDate d = days.containsKey(today) ? today : today.minusDays(1); days.containsKey(d); d = d.minusDays(1)) {
            streak++;
        }
        int longest = 0, run = 0;
        LocalDate prev = null;
        for (LocalDate d : days.keySet()) {
            run = prev != null && prev.plusDays(1).equals(d) ? run + 1 : 1;
            longest = Math.max(longest, run);
            prev = d;
        }
        LocalDate from = today.minusDays(RECENT_DAYS - 1L);
        List<DayCount> recent = days.tailMap(from, true).entrySet().stream()
                .map(e -> new DayCount(e.getKey().toString(), e.getValue())).toList();
        long total = days.values().stream().mapToLong(Integer::longValue).sum();
        return new StatsView(streak, longest, days.getOrDefault(today, 0), total, days.size(), recent, zone.getId());
    }

    /** For account deletion. */
    public void deleteAllFor(User user) {
        Query mine = query(where("userId").is(user.getId()));
        mongo.remove(mine, StudySession.class);
        mongo.remove(mine, DeckProgress.class);
        mongo.remove(mine, StudyDay.class);
    }

    // ---------- helpers ----------

    /** Adds answers to the per-card stats, ignoring cards that are no longer in the deck. */
    private static void addAnswers(Update update, Deck deck, List<Answer> answers) {
        Instant now = Instant.now();
        update.set("lastStudiedAt", now);
        if (answers.isEmpty()) {
            return;
        }
        Set<String> cardIds = deck.getCards().stream().map(Deck.Card::id).collect(Collectors.toSet());
        Map<String, int[]> tally = new LinkedHashMap<>();
        Map<String, Boolean> last = new HashMap<>();
        for (Answer a : answers) {
            if (cardIds.contains(a.cardId())) {
                tally.computeIfAbsent(a.cardId(), k -> new int[2])[a.correct() ? 0 : 1]++;
                last.put(a.cardId(), a.correct());
            }
        }
        tally.forEach((cardId, t) -> {
            String f = "cards." + cardId + ".";
            update.inc(f + "correct", t[0]).inc(f + "wrong", t[1]).set(f + "last", last.get(cardId)).set(f + "seenAt", now);
        });
    }

    private void recordActivity(User user, int cards) {
        if (cards <= 0) {
            return;
        }
        String day = LocalDate.now(user.getSettings().zone()).toString();
        mongo.upsert(query(where("userId").is(user.getId()).and("day").is(day)), new Update().inc("cards", cards),
                StudyDay.class);
    }

    private StudySession find(User user, String deckId, StudyMode mode) {
        return mongo.findOne(sessionQuery(user, deckId, mode), StudySession.class);
    }

    private static Query sessionQuery(User user, String deckId, StudyMode mode) {
        return query(where("userId").is(user.getId()).and("deckId").is(deckId).and("mode").is(mode));
    }

    private static Query progressQuery(User user, Deck deck) {
        return query(where("userId").is(user.getId()).and("deckId").is(deck.getId()));
    }

    private static SessionView view(StudySession s) {
        return new SessionView(s.getDeckId(), s.getMode().path(), s.getState(), s.getDone(), s.getTotal(),
                s.getStartedAt(), s.getUpdatedAt());
    }
}
