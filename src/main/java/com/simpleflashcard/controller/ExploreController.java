package com.simpleflashcard.controller;

import com.simpleflashcard.service.ExploreService;

import java.util.List;
import java.util.Locale;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.dto.PageResponse;
import com.simpleflashcard.dto.DeckDtos.DeckSummary;
import com.simpleflashcard.service.ExploreService.Length;
import com.simpleflashcard.service.ExploreService.Order;
import com.simpleflashcard.service.ExploreService.Search;
import com.simpleflashcard.service.ExploreService.TagCount;

/** Public decks, for everyone (no sign-in needed). */
@RestController
@RequestMapping("/api/explore")
public class ExploreController {

    private final ExploreService explore;

    public ExploreController(ExploreService explore) {
        this.explore = explore;
    }

    /**
     * {@code q} text, {@code tag} exact tag, {@code sort=relevant|popular|new} (relevant needs q; it falls back to
     * popular), {@code length=any|short|medium|long} (under 20, 20–50, over 50 cards).
     */
    @GetMapping
    public PageResponse<DeckSummary> search(@RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String tag,
            @RequestParam(defaultValue = "relevant") String sort,
            @RequestParam(defaultValue = "any") String length,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return explore.search(new Search(q, tag, parse(Order.class, sort, "sort"), parse(Length.class, length, "length")),
                Math.clamp(page, 0, 500), Math.clamp(size, 1, 50));
    }

    @GetMapping("/tags")
    public List<TagCount> tags(@RequestParam(defaultValue = "20") int limit) {
        return explore.popularTags(Math.clamp(limit, 1, 50));
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String raw, String name) {
        try {
            return Enum.valueOf(type, raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid-" + name, "Unknown " + name + ": " + raw);
        }
    }
}
