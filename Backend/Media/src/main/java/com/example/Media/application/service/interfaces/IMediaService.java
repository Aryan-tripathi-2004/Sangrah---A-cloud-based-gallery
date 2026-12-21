package com.example.Media.application.service.interfaces;

import com.example.Media.api.dto.response.BulkPermanentDeleteResponse;
import com.example.Media.api.dto.response.HealthResponse;
import com.example.Media.api.dto.response.MediaDeleteResponse;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploaderRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Facade contract for media asset lifecycle operations.
 */
public interface IMediaService {

    MediaResponse uploadMedia(String userId, MediaDomain domain, String entityRefId, MultipartFile file);

    MediaResponse uploadMedia(String userId, MediaDomain domain, String entityRefId, MultipartFile file,
                              String entityName, String uploaderUserId, String uploaderName,
                              UploaderRole uploaderRole, List<String> customTags);

    MediaResponse uploadMedia(String userId, MediaDomain domain, String entityRefId, MultipartFile file,
                              String entityName, String uploaderUserId, String uploaderName,
                              UploaderRole uploaderRole, List<String> customTags, ClassificationTag classificationTag);

    MediaResponse uploadMediaInternal(String userId, String headerUserId, MediaDomain domain, String entityRefId,
                                      MultipartFile file, String entityName, String uploaderUserId, String uploaderName,
                                      UploaderRole uploaderRole, ClassificationTag classificationTag);

    ResponseEntity<?> getMediaResponse(String mediaId, String callerUserId, String role, String acceptHeader, String rangeHeader, Boolean raw);

    void reclassifyMedia(String mediaId, MediaDomain domain, String entityRefId, String entityName, ClassificationTag classificationTag, String ownerUserId);

    MediaResponse getMediaById(String mediaId);

    MediaResponse getAuthorizedMediaDetails(String mediaId, String callerUserId, String role);

    MediaDeleteResponse deleteMedia(String mediaId, String userId, String role, String deletedByName);

    MediaDeleteResponse deleteMediaInternal(String mediaId, String userId, String headerUserId, String deletedByName);

    MediaDeleteResponse deleteMediaBulk(List<String> mediaIds, String userId, String role);

    MediaDeleteResponse deleteMediaBulkInternal(List<String> mediaIds, String userId, String headerUserId);

    MediaResponse restoreMedia(String mediaId, String userId);

    MediaResponse restoreMedia(String mediaId, String userId, String role);

    MediaDeleteResponse permanentlyDeleteMedia(String mediaId, String userId);

    MediaDeleteResponse permanentlyDeleteMedia(String mediaId, String userId, String role);

    BulkPermanentDeleteResponse permanentlyDeleteMediaBulk(List<String> mediaIds, String userId, String role);

    List<MediaResponse> listAuthorizedMedia(String userId, String callerUserId, String role, MediaDomain domain);

    Page<MediaResponse> listAuthorizedMedia(String userId, String callerUserId, String role, MediaDomain domain, Pageable pageable);

    MediaResponse cloneMediaInternal(
            String sourceMediaId,
            String targetUserId,
            MediaDomain targetDomain,
            String targetEntityRefId,
            String targetEntityName,
            ClassificationTag requestedTag,
            String uploaderUserId,
            String uploaderName,
            UploaderRole uploaderRole);

    long purgeAllUserMediaInternal(String userId);

    HealthResponse getHealth();
}
