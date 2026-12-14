package com.example.Event.shared.util;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

/**
 * Centralizes pagination validation, default sizing, and maximum bounds so controllers
 * stay free of paging arithmetic (SRP).
 */
@Component
public class PaginationPolicy {

    @Value("${event.pagination.default-page-size:20}")
    private int defaultPageSize = 20;

    @Value("${event.pagination.max-page-size:100}")
    private int maxPageSize = 100;

    @Value("${event.media.pagination.default-page-size:50}")
    private int defaultMediaPageSize = 50;

    public PaginationPolicy() {
    }

    public PaginationPolicy(int defaultPageSize, int maxPageSize, int defaultMediaPageSize) {
        this.defaultPageSize = defaultPageSize;
        this.maxPageSize = maxPageSize;
        this.defaultMediaPageSize = defaultMediaPageSize;
    }

    public Pageable resolve(Integer page, Integer size) {
        return resolve(page, size, defaultPageSize, Sort.unsorted());
    }

    public Pageable resolve(Integer page, Integer size, Sort sort) {
        return resolve(page, size, defaultPageSize, sort);
    }

    public Pageable resolveMediaPage(Integer page, Integer size) {
        return resolve(page, size, defaultMediaPageSize,
                Sort.by(new Sort.Order(Sort.Direction.DESC, "createdAt"), Sort.Order.asc("_id")));
    }

    public Pageable resolveActivityPage(Integer page, Integer size) {
        return resolve(page, size, defaultMediaPageSize,
                Sort.by(new Sort.Order(Sort.Direction.DESC, "timestamp"), Sort.Order.asc("_id")));
    }

    public Pageable resolve(Integer page, Integer size, int fallbackSize, Sort sort) {
        int safeMax = Math.max(1, maxPageSize);
        int safeFallback = Math.min(safeMax, Math.max(1, fallbackSize));
        int validPage = page != null ? Math.max(0, page) : 0;
        int validSize = size != null ? Math.min(safeMax, Math.max(1, size)) : safeFallback;
        Sort effectiveSort = sort != null ? sort : Sort.unsorted();
        return PageRequest.of(validPage, validSize, effectiveSort);
    }

    public Pageable clamp(Pageable pageable, Sort defaultSort) {
        int safeMax = Math.max(1, maxPageSize);
        int safeDefault = Math.min(safeMax, Math.max(1, defaultPageSize));
        Sort fallbackSort = defaultSort != null ? defaultSort : Sort.unsorted();
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, safeDefault, fallbackSort);
        }
        Sort effectiveSort = pageable.getSort().isSorted() ? pageable.getSort() : fallbackSort;
        if (effectiveSort.isSorted() && effectiveSort.getOrderFor("_id") == null && fallbackSort.getOrderFor("_id") != null) {
            effectiveSort = effectiveSort.and(Sort.by(Sort.Order.asc("_id")));
        }
        int validPage = Math.max(0, pageable.getPageNumber());
        int validSize = Math.min(safeMax, Math.max(1, pageable.getPageSize()));
        return PageRequest.of(validPage, validSize, effectiveSort);
    }
}
