package com.example.Media.api.dto.request;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record UpdateMediaTagsRequest(
        @NotNull(message = "Tags list cannot be null")
        List<String> tags
) {}
