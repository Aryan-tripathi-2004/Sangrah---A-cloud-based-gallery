package com.example.Billing.infrastructure.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Deserialization-safe DTO for Spring Data {@link Page} responses returned by downstream
 * microservices configured with either {@code PageSerializationMode.VIA_DTO} (nested {@code page}
 * metadata object) or classic flat {@code PageImpl} JSON payloads.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SpringPageDTO<T>(
        List<T> content,
        PageMetadata page,
        Integer number,
        Integer size,
        Long totalElements,
        Integer totalPages,
        Boolean last
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PageMetadata(
            Integer size,
            Integer number,
            Long totalElements,
            Integer totalPages
    ) {}

    public List<T> safeContent() {
        return content != null ? content : Collections.emptyList();
    }

    public int resolvedPageNumber() {
        if (page != null && page.number() != null) {
            return Math.max(0, page.number());
        }
        return number != null ? Math.max(0, number) : 0;
    }

    public int resolvedPageSize(int fallbackSize) {
        if (page != null && page.size() != null && page.size() > 0) {
            return page.size();
        }
        if (size != null && size > 0) {
            return size;
        }
        return Math.max(1, fallbackSize);
    }

    public long resolvedTotalElements() {
        if (page != null && page.totalElements() != null) {
            return Math.max(0L, page.totalElements());
        }
        if (totalElements != null) {
            return Math.max(0L, totalElements);
        }
        return safeContent().size();
    }

    public int resolvedTotalPages(int effectiveSize, long total) {
        if (page != null && page.totalPages() != null) {
            return Math.max(0, page.totalPages());
        }
        if (totalPages != null) {
            return Math.max(0, totalPages);
        }
        return effectiveSize > 0 ? (int) Math.ceil((double) total / effectiveSize) : (total > 0 ? 1 : 0);
    }

    public boolean hasNext() {
        if (last != null) {
            return !last;
        }
        int effectiveSize = resolvedPageSize(Math.max(1, safeContent().size()));
        long total = resolvedTotalElements();
        int pages = resolvedTotalPages(effectiveSize, total);
        return resolvedPageNumber() + 1 < pages;
    }

    public Page<T> toPage(Pageable requested) {
        int fallbackSize = requested != null && requested.isPaged() ? requested.getPageSize() : 20;
        int pageNum = resolvedPageNumber();
        int pageSize = resolvedPageSize(fallbackSize);
        long total = resolvedTotalElements();
        Pageable effective = requested != null && requested.isPaged()
                ? PageRequest.of(pageNum, pageSize, requested.getSort())
                : PageRequest.of(pageNum, pageSize);
        return new PageImpl<>(safeContent(), effective, total);
    }

    /**
     * Collects items across bounded downstream pages up to {@code maxPages}.
     */
    public static <T> List<T> fetchAllPages(int maxPages, IntFunction<SpringPageDTO<T>> pageFetcher) {
        List<T> collected = new ArrayList<>();
        int limit = Math.max(1, maxPages);
        for (int pageIndex = 0; pageIndex < limit; pageIndex++) {
            SpringPageDTO<T> batch = pageFetcher.apply(pageIndex);
            if (batch == null || batch.safeContent().isEmpty()) {
                break;
            }
            collected.addAll(batch.safeContent());
            if (!batch.hasNext()) {
                break;
            }
        }
        return collected;
    }

    /**
     * Collects items across all downstream pages up to {@code maxPages}.
     * Throws {@link IllegalStateException} when additional pages remain beyond {@code maxPages}
     * so callers never silently return truncated results as complete.
     */
    public static <T> List<T> fetchAllPagesStrict(
            int maxPages, String resourceLabel, IntFunction<SpringPageDTO<T>> pageFetcher) {
        List<T> collected = new ArrayList<>();
        int limit = Math.max(1, maxPages);
        for (int pageIndex = 0; pageIndex < limit; pageIndex++) {
            SpringPageDTO<T> batch = pageFetcher.apply(pageIndex);
            if (batch == null || batch.safeContent().isEmpty()) {
                return collected;
            }
            collected.addAll(batch.safeContent());
            if (!batch.hasNext()) {
                return collected;
            }
        }
        throw new IllegalStateException(
                "Incomplete fetch for " + resourceLabel + ": exceeded maxPages=" + limit);
    }
}
