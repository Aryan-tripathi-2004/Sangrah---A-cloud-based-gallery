package com.example.Gallery.api.dto.request;

import java.util.List;

public record UpdateGalleryMediaRequest(
        String description,
        Boolean isFavorite,
        List<String> tags
) {}
