package com.example.Gallery.infrastructure.mapper;

import com.example.Gallery.api.dto.response.MediaItemResponse;
import com.example.Gallery.infrastructure.persistence.document.GalleryMediaDocument;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING,
    injectionStrategy = InjectionStrategy.CONSTRUCTOR,
    unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface GalleryMediaMapper {

    @Mapping(target = "id", source = "id")
    @Mapping(target = "visibilityStatus", source = "visibility")
    @Mapping(target = "isFavorite", expression = "java(Boolean.TRUE.equals(document.getIsFavorite()))")
    @Mapping(target = "tags", expression = "java(document.getTags() != null ? document.getTags() : java.util.List.of())")
    MediaItemResponse toMediaItemResponse(GalleryMediaDocument document);

    default LocalDateTime map(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    default Instant map(LocalDateTime localDateTime) {
        return localDateTime == null ? null : localDateTime.toInstant(ZoneOffset.UTC);
    }
}
