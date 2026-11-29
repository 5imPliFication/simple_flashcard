package com.simpleflashcard.social;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.bson.types.ObjectId;

import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import com.simpleflashcard.common.ApiException;
import com.simpleflashcard.common.PageResponse;
import com.simpleflashcard.deck.Deck;
import com.simpleflashcard.deck.DeckService;
import com.simpleflashcard.deck.Visibility;
import com.simpleflashcard.social.SocialDtos.ReportView;
import com.simpleflashcard.user.User;

/**
 * What admins do with reports. Hiding a deck takes it off profiles, share links and search for everyone but its
 * owner, and closes its open reports. {@code moderation.reportCount} on the deck counts open reports.
 */
@Service
public class ModerationService {

    private final MongoTemplate mongo;
    private final DeckService decks;

    public ModerationService(MongoTemplate mongo, DeckService decks) {
        this.mongo = mongo;
        this.decks = decks;
    }

    public PageResponse<ReportView> list(Report.Status status, int page, int size) {
        Query q = query(where("status").is(status)).with(Sort.by(Sort.Direction.DESC, "createdAt"))
                .skip((long) page * size).limit(size);
        List<Report> reports = mongo.find(q, Report.class);
        long total = mongo.count(query(where("status").is(status)), Report.class);

        Query dq = query(where("id").in(reports.stream().map(Report::getDeckId).distinct().toList()));
        dq.fields().include("title", "owner", "moderation", "visibility");
        Map<String, Deck> deckById = mongo.find(dq, Deck.class).stream()
                .collect(Collectors.toMap(Deck::getId, Function.identity()));
        Query uq = query(where("id").in(reports.stream().map(Report::getReporterId).distinct().toList()));
        uq.fields().include("handle");
        Map<String, String> handleById = mongo.find(uq, User.class).stream()
                .filter(u -> u.getHandle() != null)
                .collect(Collectors.toMap(User::getId, User::getHandle));

        List<ReportView> items = reports.stream().map(r -> {
            Deck d = deckById.get(r.getDeckId());
            return new ReportView(r.getId(), r.getDeckId(), d == null ? "(deleted deck)" : d.getTitle(),
                    d == null || d.getOwner() == null ? null : d.getOwner().handle(),
                    d != null && d.getModeration() != null && d.getModeration().hidden(),
                    d != null && d.getVisibility() == Visibility.PUBLIC,
                    r.getReason(), r.getDetails(), handleById.get(r.getReporterId()), r.getStatus(),
                    r.getCreatedAt(), r.getResolvedAt());
        }).toList();
        return PageResponse.of(items, page, size, total);
    }

    public void setHidden(User admin, String deckId, boolean hidden) {
        Deck deck = decks.readable(admin, deckId);
        decks.setRaw(deck.getId(), "moderation.hidden", hidden);
        if (hidden) {
            mongo.updateMulti(query(where("deckId").is(deck.getId()).and("status").is(Report.Status.OPEN)),
                    closed(admin, Report.Status.RESOLVED), Report.class);
            decks.setRaw(deck.getId(), "moderation.reportCount", 0);
        }
    }

    public void dismiss(User admin, String reportId) {
        Report r = ObjectId.isValid(reportId)
                ? mongo.findAndModify(query(where("id").is(reportId).and("status").is(Report.Status.OPEN)),
                        closed(admin, Report.Status.DISMISSED), FindAndModifyOptions.options().returnNew(false),
                        Report.class)
                : null;
        if (r == null) {
            throw ApiException.notFound("Open report");
        }
        decks.bumpStat(r.getDeckId(), "moderation.reportCount", -1);
    }

    private static Update closed(User admin, Report.Status status) {
        return new Update().set("status", status).set("resolvedAt", Instant.now())
                .set("resolvedBy", new ObjectId(admin.getId()));
    }
}
