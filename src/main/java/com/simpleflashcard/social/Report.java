package com.simpleflashcard.social;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/** Someone flagged a public deck. One open report per person per deck. */
@Document("reports")
public class Report {

    public enum Reason { SPAM, OFFENSIVE, COPYRIGHT, OTHER }

    /** OPEN until a moderator hides the deck (RESOLVED) or decides it's fine (DISMISSED). */
    public enum Status { OPEN, RESOLVED, DISMISSED }

    @Id
    private String id;
    @Field(targetType = FieldType.OBJECT_ID)
    private String deckId;
    @Field(targetType = FieldType.OBJECT_ID)
    private String reporterId;
    private Reason reason;
    private String details;
    private Status status = Status.OPEN;
    private Instant createdAt;
    private Instant resolvedAt;
    @Field(targetType = FieldType.OBJECT_ID)
    private String resolvedBy;

    public String getId() { return id; }
    public String getDeckId() { return deckId; }
    public void setDeckId(String deckId) { this.deckId = deckId; }
    public String getReporterId() { return reporterId; }
    public void setReporterId(String reporterId) { this.reporterId = reporterId; }
    public Reason getReason() { return reason; }
    public void setReason(Reason reason) { this.reason = reason; }
    public String getDetails() { return details; }
    public void setDetails(String details) { this.details = details; }
    public Status getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getResolvedAt() { return resolvedAt; }
}
