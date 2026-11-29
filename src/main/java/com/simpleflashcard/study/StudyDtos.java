package com.simpleflashcard.study;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class StudyDtos {

    /** Same rule as card ids in DeckService. */
    static final String CARD_ID = "^[A-Za-z0-9_-]{1,32}$";

    private StudyDtos() {
    }

    /** One multiple-choice answer, used for per-card stats. */
    public record Answer(@NotNull @Pattern(regexp = CARD_ID) String cardId, boolean correct) {
    }

    /**
     * Where a study session is up to. The frontend owns the meaning; the server only stores and bounds it.
     * Flashcards use order/index/side/shuffled. Learn uses order (the queue), side, mastered, attempts, correct, misses.
     */
    public record SessionState(
            @Size(max = 5000) List<@NotNull @Pattern(regexp = CARD_ID) String> order,
            @Min(0) @Max(5000) int index,
            @Pattern(regexp = "term|definition") String side,
            boolean shuffled,
            @Size(max = 5000) List<@NotNull @Pattern(regexp = CARD_ID) String> mastered,
            @Min(0) @Max(1_000_000) int attempts,
            @Min(0) @Max(1_000_000) int correct,
            @Size(max = 5000) Map<@NotNull @Pattern(regexp = CARD_ID) String, @NotNull @Min(0) @Max(1_000_000) Integer> misses) {
    }

    /**
     * Saves the session. {@code answers} and {@code seen} are what happened since the last save:
     * answers update per-card stats, and both count towards today's activity.
     */
    public record SessionSave(
            @NotNull @Valid SessionState state,
            @Min(0) @Max(5000) int done,
            @Min(1) @Max(5000) int total,
            boolean finished,
            @Size(max = 500) List<@NotNull @Valid Answer> answers,
            @Min(0) @Max(5000) int seen) {
    }

    /** Answers outside a saved session (e.g. practising only the weak cards). */
    public record AnswersRequest(@NotNull @Size(min = 1, max = 500) List<@NotNull @Valid Answer> answers) {
    }

    public record SessionView(String deckId, String mode, SessionState state, int done, int total,
            Instant startedAt, Instant updatedAt) {
    }

    /** "Continue studying" on the home page. */
    public record RecentSession(String deckId, String title, String mode, int done, int total, Instant updatedAt) {
    }

    public record TestResultRequest(
            @Min(0) @Max(5000) int correct,
            @Min(1) @Max(5000) int total,
            @Size(max = 5000) List<@NotNull @Valid Answer> answers) {
    }

    public record DayCount(String day, int cards) {
    }

    /** Days are in the user's time zone. {@code recent} only lists days with activity. */
    public record StatsView(int streak, int longestStreak, int today, long totalCards, int activeDays,
            List<DayCount> recent, String timeZone) {
    }
}
