package com.example.Event.infrastructure.mapper;

import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring")
public interface EventActivityLogMapper {

    @Mapping(target = "actorAvatarUrl", ignore = true)
    EventActivityLogResponse toResponse(EventActivityLogDocument document);

    @Mapping(target = "actorName", source = "resolvedActorName")
    @Mapping(target = "actorAvatarUrl", source = "actorAvatarUrl")
    @Mapping(target = "details", source = "resolvedDetails")
    EventActivityLogResponse toResponse(
            EventActivityLogDocument document,
            String resolvedActorName,
            String actorAvatarUrl,
            String resolvedDetails);

    List<EventActivityLogResponse> toResponseList(List<EventActivityLogDocument> documents);
}
