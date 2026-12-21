package com.example.Gallery.application.service.interfaces;

import com.example.Gallery.api.dto.request.BulkMediaActionRequest;
import com.example.Gallery.api.dto.request.GalleryChunkUploadInitRequest;
import com.example.Gallery.api.dto.request.ShareToEventRequest;
import com.example.Gallery.api.dto.request.UpdateGalleryMediaRequest;
import com.example.Gallery.api.dto.response.GalleryChunkUploadSessionResponse;
import com.example.Gallery.api.dto.response.GalleryCountsResponse;
import com.example.Gallery.api.dto.response.GalleryMediaListResponse;
import com.example.Gallery.api.dto.response.MediaDeleteResponse;
import com.example.Gallery.api.dto.response.MediaItemResponse;
import com.example.Gallery.api.dto.response.QuotaResponse;
import com.example.Gallery.api.dto.response.ShareToEventResponse;
import com.example.Gallery.api.dto.response.StorageUsageResponse;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.time.Instant;

public interface IGalleryMediaService {
    MediaItemResponse uploadMedia(String userId, MultipartFile file);

    default MediaItemResponse upload(MultipartFile file, String userId) {
        return uploadMedia(userId, file);
    }

    StorageUsageResponse getStorageUsage(String userId);
    MediaItemResponse getMedia(String userId, String mediaId);
    Resource getMediaFile(String userId, String mediaId);
    ResponseEntity<?> getMediaResponse(String userId, String mediaId, String acceptHeader);

    default ResponseEntity<?> getMediaResponse(String userId, String mediaId, String acceptHeader, String rangeHeader, Boolean raw) {
        return getMediaResponse(userId, mediaId, acceptHeader);
    }
    MediaDeleteResponse deleteMedia(String userId, String mediaId);
    void restoreMedia(String mediaId, String userId);
    MediaDeleteResponse permanentlyDeleteMedia(String userId, String mediaId);
    GalleryMediaListResponse listUserMedia(String userId);
    GalleryMediaListResponse listUserMedia(String userId, int page, int size);
    GalleryMediaListResponse listUserMedia(
            String userId, int page, int size,
            String type, Boolean favoritesOnly, Boolean trashed,
            Instant startDate, Instant endDate, String sort);
    GalleryCountsResponse getCounts(String userId);
    MediaItemResponse updateMediaMetadata(String userId, String mediaId, UpdateGalleryMediaRequest request);
    MediaDeleteResponse bulkFavorite(String userId, BulkMediaActionRequest request);
    MediaDeleteResponse bulkDelete(String userId, BulkMediaActionRequest request);
    MediaDeleteResponse bulkRestore(String userId, BulkMediaActionRequest request);
    MediaDeleteResponse bulkPermanentDelete(String userId, BulkMediaActionRequest request);
    ResponseEntity<StreamingResponseBody> bulkDownloadZip(String userId, BulkMediaActionRequest request);
    GalleryChunkUploadSessionResponse initChunkUpload(String userId, GalleryChunkUploadInitRequest request);
    MediaItemResponse completeChunkUpload(String userId, String sessionId);
    ShareToEventResponse shareToEvent(String userId, String mediaId, ShareToEventRequest request);
    void purgeUserGalleryData(String userId);
    QuotaResponse getQuota();
}
