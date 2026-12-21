package com.example.Gallery.api.dto.response;

public record GalleryCountsResponse(
        long photos,
        long videos,
        long favorites,
        long trash,
        long totalActive
) {}
