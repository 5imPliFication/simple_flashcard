package com.simpleflashcard.study;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

import com.simpleflashcard.study.StudyDtos.SessionState;

/**
 * The latest flashcards or learn session for one user, deck and mode, so it can be resumed on any device.
 * There's at most one per (user, deck, mode): starting again after finishing reuses the document.
 */
@Document("studySessions")
public class StudySession {

    @Id
    private String id;
    @Field(targetType = FieldType.OBJECT_ID)
    private String userId;
    @Field(targetType = FieldType.OBJECT_ID)
    private String deckId;
    private StudyMode mode;
    private SessionState state;
    private int done;
    private int total;
    private boolean finished;
    private Instant startedAt;
    private Instant updatedAt;
    private Instant completedAt;

    public String getId() { return id; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getDeckId() { return deckId; }
    public void setDeckId(String deckId) { this.deckId = deckId; }
    public StudyMode getMode() { return mode; }
    public void setMode(StudyMode mode) { this.mode = mode; }
    public SessionState getState() { return state; }
    public void setState(SessionState state) { this.state = state; }
    public int getDone() { return done; }
    public void setDone(int done) { this.done = done; }
    public int getTotal() { return total; }
    public void setTotal(int total) { this.total = total; }
    public boolean isFinished() { return finished; }
    public void setFinished(boolean finished) { this.finished = finished; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
}
