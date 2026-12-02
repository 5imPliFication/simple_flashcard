package com.simpleflashcard.model;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/** One user's progress on one deck: test scores plus how they've done on each card. */
@Document("deckProgress")
public class DeckProgress {

    /**
     * Answers on one card in learn and test mode. {@code last} is whether the most recent answer was right.
     * The same rules live in the frontend's LocalStore, for guests.
     */
    public record CardStat(int correct, int wrong, Boolean last, Instant seenAt) {

        /** Got it right last time, and more often right than wrong. */
        public boolean known() {
            return Boolean.TRUE.equals(last) && correct > wrong;
        }

        /** Missed last time, or missed more often than not. Getting it right again moves it to "learning". */
        public boolean weak() {
            return wrong > 0 && (!Boolean.TRUE.equals(last) || wrong > correct);
        }
    }

    @Id
    private String id;
    @Field(targetType = FieldType.OBJECT_ID)
    private String userId;
    @Field(targetType = FieldType.OBJECT_ID)
    private String deckId;
    private Integer bestTestPct;
    private Integer lastTestPct;
    private int testsTaken;
    private Instant lastStudiedAt;
    /** Card id → stats. Card ids only use [A-Za-z0-9_-], so they're safe as field names. */
    private Map<String, CardStat> cards = new HashMap<>();
    /** Card ids the user starred to come back to later. */
    private Set<String> starred = new LinkedHashSet<>();

    public String getId() { return id; }
    public String getUserId() { return userId; }
    public String getDeckId() { return deckId; }
    public Integer getBestTestPct() { return bestTestPct; }
    public Integer getLastTestPct() { return lastTestPct; }
    public int getTestsTaken() { return testsTaken; }
    public Instant getLastStudiedAt() { return lastStudiedAt; }
    public Map<String, CardStat> getCards() { return cards == null ? Map.of() : cards; }
    public Set<String> getStarred() { return starred == null ? Set.of() : starred; }
}
