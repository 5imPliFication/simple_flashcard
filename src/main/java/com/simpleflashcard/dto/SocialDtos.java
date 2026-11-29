package com.simpleflashcard.dto;

import com.simpleflashcard.model.Report;

import java.time.Instant;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class SocialDtos {

    private SocialDtos() {
    }

    /** After liking/bookmarking: whether it's on now, and the deck's new total. */
    public record ReactionView(boolean active, long count) {
    }

    public record ReportRequest(@NotNull Report.Reason reason, @Size(max = 500) String details) {
    }

    public record HiddenRequest(boolean hidden) {
    }

    /** A report as moderators see it. */
    public record ReportView(String id, String deckId, String deckTitle, String ownerHandle, boolean deckHidden,
            boolean deckPublic, Report.Reason reason, String details, String reporterHandle, Report.Status status,
            Instant createdAt, Instant resolvedAt) {
    }
}
