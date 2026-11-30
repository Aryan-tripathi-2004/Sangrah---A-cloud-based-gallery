package com.example.Billing.shared.util;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Collections;
import java.util.List;

/**
 * Shared utility for clamping incoming {@link Pageable} parameters and slicing
 * aggregated in-memory collections into Spring Data {@link Page} instances safely.
 */
public final class PaginationUtils {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    private PaginationUtils() {
    }

    public static Pageable clamp(Pageable pageable, int defaultSize, int maxSize) {
        return clamp(pageable, defaultSize, maxSize, Sort.unsorted());
    }

    public static Pageable clamp(Pageable pageable, int defaultSize, int maxSize, Sort defaultSort) {
        Sort fallbackSort = defaultSort != null ? defaultSort : Sort.unsorted();
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, Math.min(maxSize, Math.max(1, defaultSize)), fallbackSort);
        }
        int validPage = Math.max(0, pageable.getPageNumber());
        int requestedSize = pageable.getPageSize() > 0 ? pageable.getPageSize() : defaultSize;
        int validSize = Math.min(maxSize, Math.max(1, requestedSize));
        Sort effectiveSort = pageable.getSort().isSorted() ? pageable.getSort() : fallbackSort;
        return PageRequest.of(validPage, validSize, effectiveSort);
    }

    public static <T> Page<T> toPage(List<T> items, Pageable pageable) {
        return toPage(items, pageable, DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE);
    }

    public static <T> Page<T> toPage(List<T> items, Pageable pageable, int defaultSize, int maxSize) {
        Pageable effectivePageable = clamp(pageable, defaultSize, maxSize);
        if (items == null || items.isEmpty()) {
            return new PageImpl<>(Collections.emptyList(), effectivePageable, 0);
        }
        int total = items.size();
        int fromIndex = (int) Math.min((long) effectivePageable.getPageNumber() * effectivePageable.getPageSize(), total);
        int toIndex = Math.min(fromIndex + effectivePageable.getPageSize(), total);
        return new PageImpl<>(items.subList(fromIndex, toIndex), effectivePageable, total);
    }
}
