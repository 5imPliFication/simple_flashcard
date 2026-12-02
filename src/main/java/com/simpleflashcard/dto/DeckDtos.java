package com.simpleflashcard.dto;

import com.simpleflashcard.model.Deck;
import com.simpleflashcard.model.DeckProgress;
import com.simpleflashcard.model.Visibility;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class DeckDtos {

    private DeckDtos() {
    }

    // ---------- requests ----------

    public record CardInput(
            @Size(max = 32) String id,
            @Size(max = 1000) String term,
            @Size(max = 4000) String definition) {
    }

    /** Create or replace a deck. {@code version} is required when replacing. */
    public record DeckInput(
            @NotBlank @Size(max = 120) String title,
            @Size(max = 300) String description,
            @Size(max = 10) List<@NotNull @Size(max = 30) String> tags,
            @NotNull @Size(min = 1, max = 5000) List<@NotNull @Valid CardInput> cards,
            /** Null keeps the current visibility (or the owner's default for a new deck). */
            Visibility visibility,
            Long version) {
    }

    public record BulkRequest(@NotNull @Size(min = 1, max = 50) List<@NotNull @Valid DeckInput> decks) {
    }

    // ---------- responses ----------

    /**
     * {@code known}/{@code weak} count cards (see {@link DeckProgress.CardStat}); {@code cards} has the per-card stats;
     * {@code starred} lists the card ids the user starred.
     */
    public record ProgressView(Integer bestTestPct, Integer lastTestPct, int testsTaken, Instant lastStudiedAt,
            int known, int weak, Map<String, DeckProgress.CardStat> cards, List<String> starred) {

        public static ProgressView of(DeckProgress p) {
            if (p == null) {
                return null;
            }
            Map<String, DeckProgress.CardStat> cards = p.getCards();
            int known = (int) cards.values().stream().filter(DeckProgress.CardStat::known).count();
            int weak = (int) cards.values().stream().filter(DeckProgress.CardStat::weak).count();
            return new ProgressView(p.getBestTestPct(), p.getLastTestPct(), p.getTestsTaken(), p.getLastStudiedAt(),
                    known, weak, cards, List.copyOf(p.getStarred()));
        }
    }

    /** {@code bestTestPct} and {@code known} are the viewer's own progress (null on other people's lists). */
    public record DeckSummary(String id, String title, String description, List<String> tags,
            Visibility visibility, int cardCount, List<String> preview, Integer bestTestPct, Integer known,
            String ownerHandle, long likes, Instant updatedAt) {
    }

    /**
     * {@code liked}/{@code bookmarked} are the viewer's own, and null for guests.
     * {@code hidden} means a moderator hid it; only the owner (and admins) can still open it.
     */
    public record DeckView(String id, String title, String description, List<String> tags, Visibility visibility,
            String shareId, List<Deck.Card> cards, int cardCount, Deck.Owner owner, Deck.Stats stats, Long version,
            Instant createdAt, Instant updatedAt, boolean mine, ProgressView progress, boolean hidden,
            Deck.CopiedFrom copiedFrom, Boolean liked, Boolean bookmarked) {

        public DeckView withViewer(boolean liked, boolean bookmarked) {
            return new DeckView(id, title, description, tags, visibility, shareId, cards, cardCount, owner, stats,
                    version, createdAt, updatedAt, mine, progress, hidden, copiedFrom, liked, bookmarked);
        }
    }

    /** What a share link points at. */
    public record DeckRef(String id) {
    }

    public record BulkResult(int created, List<String> ids) {
    }

    public record ExportCard(String term, String definition) {
    }

    public record ExportDeck(String title, String description, List<String> tags, List<ExportCard> cards) {
    }

    /** Same layout the frontend's JSON import understands. */
    public record ExportResponse(String app, int version, Instant exportedAt, List<ExportDeck> decks) {
    }
}
