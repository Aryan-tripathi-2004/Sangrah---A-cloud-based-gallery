package com.example.Gallery.application.service.interfaces;

import com.example.Gallery.api.dto.response.GalleryMediaListResponse;
import com.example.Gallery.api.dto.response.MediaDeleteResponse;
import com.example.Gallery.api.dto.response.MediaItemResponse;
import com.example.Gallery.api.dto.response.QuotaResponse;
import com.example.Gallery.api.dto.response.StorageUsageResponse;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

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
    GalleryMediaListResponse listUserMedia(String userId);
    GalleryMediaListResponse listUserMedia(String userId, int page, int size);
    QuotaResponse getQuota();
}
