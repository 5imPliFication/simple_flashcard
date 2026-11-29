package com.simpleflashcard.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/** A deck with its cards embedded: a deck is always read and saved as one unit. */
@Document("decks")
public class Deck {

    public record Card(String id, String term, String definition) {
    }

    /** Copy of the owner's public details so lists don't need a join. */
    public record Owner(String handle, String name, String avatarUrl) {
    }

    public record Stats(long views, long likes, long bookmarks, long studies, long copies) {
        public static final Stats ZERO = new Stats(0, 0, 0, 0, 0);
    }

    public record Moderation(boolean hidden, int reportCount) {
        public static final Moderation NONE = new Moderation(false, 0);
    }

    public record CopiedFrom(String deckId, String shareId, String ownerHandle) {
    }

    @Id
    private String id;
    @Field(targetType = FieldType.OBJECT_ID)
    private String ownerId;
    private Owner owner;
    private String title;
    private String description = "";
    private List<String> tags = new ArrayList<>();
    private Visibility visibility = Visibility.PRIVATE;
    /** Random id used in share links (/d/{shareId}). */
    private String shareId;
    private List<Card> cards = new ArrayList<>();
    private int cardCount;
    private Stats stats = Stats.ZERO;
    private Moderation moderation = Moderation.NONE;
    private CopiedFrom copiedFrom;
    /** Bumped on every save; used to detect edits from another tab or device. */
    @Version
    private Long version;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant publishedAt;

    public boolean isOwnedBy(String userId) {
        return ownerId != null && ownerId.equals(userId);
    }

    public boolean isPubliclyVisible() {
        return visibility == Visibility.PUBLIC && (moderation == null || !moderation.hidden());
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }
    public Owner getOwner() { return owner; }
    public void setOwner(Owner owner) { this.owner = owner; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public List<String> getTags() { return tags; }
    public void setTags(List<String> tags) { this.tags = tags; }
    public Visibility getVisibility() { return visibility; }
    public void setVisibility(Visibility visibility) { this.visibility = visibility; }
    public String getShareId() { return shareId; }
    public void setShareId(String shareId) { this.shareId = shareId; }
    public List<Card> getCards() { return cards; }
    public void setCards(List<Card> cards) { this.cards = cards; }
    public int getCardCount() { return cardCount; }
    public void setCardCount(int cardCount) { this.cardCount = cardCount; }
    public Stats getStats() { return stats; }
    public void setStats(Stats stats) { this.stats = stats; }
    public Moderation getModeration() { return moderation; }
    public void setModeration(Moderation moderation) { this.moderation = moderation; }
    public CopiedFrom getCopiedFrom() { return copiedFrom; }
    public void setCopiedFrom(CopiedFrom copiedFrom) { this.copiedFrom = copiedFrom; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
}
