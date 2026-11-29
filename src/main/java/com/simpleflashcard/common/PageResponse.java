package com.simpleflashcard.common;

import java.util.List;

/** One page of a list. {@code page} is zero-based. */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

    public static <T> PageResponse<T> of(List<T> items, int page, int size, long totalItems) {
        int totalPages = (int) Math.ceil(totalItems / (double) size);
        return new PageResponse<>(items, page, size, totalItems, totalPages);
    }
}
