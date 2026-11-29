package com.simpleflashcard.model;

import java.util.Locale;

import com.simpleflashcard.exception.ApiException;

/** Modes that can be paused and resumed. Tests are one sitting, so they only record results. */
public enum StudyMode {
    FLASH, LEARN;

    public static StudyMode parse(String raw) {
        try {
            return valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.notFound("Study mode");
        }
    }

    public String path() {
        return name().toLowerCase(Locale.ROOT);
    }
}
