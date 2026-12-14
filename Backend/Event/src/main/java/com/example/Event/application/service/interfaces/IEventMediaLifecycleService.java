package com.example.Event.application.service.interfaces;

import com.example.Event.api.dto.request.EventChunkUploadInitRequest;
import com.example.Event.api.dto.response.BulkEventMediaDeleteResponse;
import com.example.Event.api.dto.response.EventChunkUploadSessionResponse;
import com.example.Event.api.dto.response.EventMediaCollectionResponse;
import com.example.Event.api.dto.response.EventMediaDetailResponse;
import com.example.Event.api.dto.response.EventMediaFileResponse;
import com.example.Event.api.dto.response.EventMediaUploadResponse;
import com.example.Event.api.dto.response.MessageResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.List;

/**
 * Service contract managing Event media uploads, authorized streaming, bulk export, and Recycle Bin soft-deletes.
 */
public interface IEventMediaLifecycleService {

    EventMediaFileResponse getMediaFile(String eventId, String mediaId, String userId);

    ResponseEntity<?> getMediaResponse(String eventId, String mediaId, String acceptHeader, String rangeHeader, String userId);

    EventMediaUploadResponse uploadMedia(String eventId, MultipartFile file, String userId, String userEmail);

    EventChunkUploadSessionResponse initChunkUpload(String eventId, EventChunkUploadInitRequest request, String userId, String userEmail);

    EventMediaUploadResponse completeChunkUpload(String eventId, String sessionId, String userId, String userEmail);

    EventMediaCollectionResponse getTimeline(String eventId, String userId);

    EventMediaCollectionResponse getTimeline(String eventId, String userId, Pageable pageable);

    EventMediaCollectionResponse listEventMedia(String eventId, String userId);

    EventMediaCollectionResponse listEventMedia(String eventId, String userId, Pageable pageable);

    EventMediaCollectionResponse getMediaCollection(String eventId, String userId, String view, Integer page, Integer size);

    EventMediaDetailResponse getMedia(String eventId, String mediaId, String userId);

    MessageResponse deleteMedia(String eventId, String mediaId, String userId);

    BulkEventMediaDeleteResponse bulkDeleteMedia(String eventId, List<String> mediaIds, String userId);

    ResponseEntity<StreamingResponseBody> bulkDownloadZip(String eventId, List<String> mediaIds, String userId);
}
