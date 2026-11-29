package com.simpleflashcard.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

/** How many cards a user studied on one day (in their time zone). Streaks are counted from these. */
@Document("studyDays")
public class StudyDay {

    @Id
    private String id;
    @Field(targetType = FieldType.OBJECT_ID)
    private String userId;
    /** ISO date, e.g. 2026-11-29. Sorts correctly as a string. */
    private String day;
    private int cards;

    public String getId() { return id; }
    public String getUserId() { return userId; }
    public String getDay() { return day; }
    public int getCards() { return cards; }
}
