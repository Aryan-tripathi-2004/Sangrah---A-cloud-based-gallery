package com.example.Event.infrastructure.mapper;

import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(componentModel = "spring")
public interface EventActivityLogMapper {
    EventActivityLogResponse toResponse(EventActivityLogDocument document);
    List<EventActivityLogResponse> toResponseList(List<EventActivityLogDocument> documents);
}
