package com.example.Media.application.service.impl;

import com.example.Media.api.dto.response.BulkPermanentDeleteResponse;
import com.example.Media.api.dto.response.HealthResponse;
import com.example.Media.api.dto.response.MediaDeleteResponse;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.application.service.interfaces.IMediaAuthorizationService;
import com.example.Media.application.service.interfaces.IMediaContentResolver;
import com.example.Media.application.service.interfaces.IMediaService;
import com.example.Media.application.service.interfaces.IMediaStorageLifecycleService;
import com.example.Media.infrastructure.mapper.MediaMapper;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.infrastructure.persistence.repository.MediaRepository;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploaderRole;
import com.example.Media.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Slim orchestrator delegating media authorization, storage lifecycle, and content streaming
 * to dedicated single-responsibility collaborators without Spring proxy self-invocation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaServiceImpl implements IMediaService {

    private final MediaRepository mediaRepository;
    private final MediaMapper mediaMapper;
    private final IMediaAuthorizationService authorizationService;
    private final IMediaContentResolver contentResolver;
    private final IMediaStorageLifecycleService lifecycleService;

    @Override
    public MediaResponse uploadMedia(String userId, MediaDomain domain, String entityRefId, MultipartFile file) {
        return lifecycleService.uploadAndPersist(
                userId, domain, entityRefId, file, null, userId, null, UploaderRole.OWNER, null, null);
    }

    @Override
    public MediaResponse uploadMedia(String userId, MediaDomain domain, String entityRefId, MultipartFile file,
                                     String entityName, String uploaderUserId, String uploaderName,
                                     UploaderRole uploaderRole, List<String> customTags) {
        return lifecycleService.uploadAndPersist(
                userId, domain, entityRefId, file, entityName, uploaderUserId, uploaderName, uploaderRole, customTags, null);
    }

    @Override
    public MediaResponse uploadMedia(String userId, MediaDomain domain, String entityRefId, MultipartFile file,
                                     String entityName, String uploaderUserId, String uploaderName,
                                     UploaderRole uploaderRole, List<String> customTags, ClassificationTag classificationTag) {
        return lifecycleService.uploadAndPersist(
                userId, domain, entityRefId, file, entityName, uploaderUserId, uploaderName, uploaderRole, customTags, classificationTag);
    }

    @Override
    public MediaResponse uploadMediaInternal(String userId, String headerUserId, MediaDomain domain, String entityRefId,
                                             MultipartFile file, String entityName, String uploaderUserId, String uploaderName,
                                             UploaderRole uploaderRole, ClassificationTag classificationTag) {
        String resolvedOwner = resolveInternalActor(userId, headerUserId, true);
        return lifecycleService.uploadAndPersist(
                resolvedOwner, domain, entityRefId, file, entityName, uploaderUserId, uploaderName, uploaderRole, null, classificationTag);
    }

    @Override
    public ResponseEntity<?> getMediaResponse(
            String mediaId,
            String callerUserId,
            String role,
            String acceptHeader,
            String rangeHeader,
            Boolean raw) {
        MediaDocument mediaDoc = findActiveOrRecycledMedia(mediaId);
        authorizationService.verifyCanRead(mediaDoc, callerUserId, role);
        return contentResolver.buildMediaResponse(mediaDoc, acceptHeader, rangeHeader, raw);
    }

    @Override
    public MediaResponse getMediaById(String mediaId) {
        return mediaMapper.toResponse(findActiveOrRecycledMedia(mediaId));
    }

    @Override
    public MediaResponse getAuthorizedMediaDetails(String mediaId, String callerUserId, String role) {
        MediaDocument mediaDoc = findActiveOrRecycledMedia(mediaId);
        authorizationService.verifyCanRead(mediaDoc, callerUserId, role);
        return mediaMapper.toResponse(mediaDoc);
    }

    @Override
    public MediaDeleteResponse deleteMedia(String mediaId, String userId, String role, String deletedByName) {
        return lifecycleService.softDelete(mediaId, userId, role, deletedByName);
    }

    @Override
    public MediaDeleteResponse deleteMediaInternal(String mediaId, String userId, String headerUserId, String deletedByName) {
        String actorId = resolveInternalActor(userId, headerUserId, false);
        return lifecycleService.softDelete(mediaId, actorId, "INTERNAL", deletedByName);
    }

    @Override
    public MediaDeleteResponse deleteMediaBulk(List<String> mediaIds, String userId, String role) {
        return lifecycleService.softDeleteBulk(mediaIds, userId, role);
    }

    @Override
    public MediaDeleteResponse deleteMediaBulkInternal(List<String> mediaIds, String userId, String headerUserId) {
        String actorId = resolveInternalActor(userId, headerUserId, false);
        return lifecycleService.softDeleteBulk(mediaIds, actorId, "INTERNAL");
    }

    private static String resolveInternalActor(String userId, String headerUserId, boolean required) {
        String resolved = (userId != null && !userId.isBlank())
                ? userId.trim()
                : (headerUserId != null && !headerUserId.isBlank() ? headerUserId.trim() : null);
        if (required && resolved == null) {
            throw new IllegalArgumentException("Owner userId is required for internal upload");
        }
        return resolved;
    }

    @Override
    public MediaResponse restoreMedia(String mediaId, String userId) {
        return lifecycleService.restore(mediaId, userId, null);
    }

    @Override
    public MediaResponse restoreMedia(String mediaId, String userId, String role) {
        return lifecycleService.restore(mediaId, userId, role);
    }

    @Override
    public MediaDeleteResponse permanentlyDeleteMedia(String mediaId, String userId) {
        return lifecycleService.permanentlyDelete(mediaId, userId, null);
    }

    @Override
    public MediaDeleteResponse permanentlyDeleteMedia(String mediaId, String userId, String role) {
        return lifecycleService.permanentlyDelete(mediaId, userId, role);
    }

    @Override
    public BulkPermanentDeleteResponse permanentlyDeleteMediaBulk(List<String> mediaIds, String userId, String role) {
        return lifecycleService.permanentlyDeleteBulk(mediaIds, userId, role);
    }

    @Override
    public void reclassifyMedia(String mediaId, MediaDomain domain, String entityRefId, String entityName,
                                ClassificationTag classificationTag, String ownerUserId) {
        lifecycleService.reclassify(mediaId, domain, entityRefId, entityName, classificationTag, ownerUserId);
    }

    @Override
    public List<MediaResponse> listAuthorizedMedia(String userId, String callerUserId, String role, MediaDomain domain) {
        authorizationService.verifyCanAccessUserMedia(userId, callerUserId, role);
        List<MediaDocument> docs = domain != null
                ? mediaRepository.findByUserIdAndDomainAndDeletedAtIsNull(userId, domain.normalizeForPersistence())
                : mediaRepository.findByUserIdAndDeletedAtIsNull(userId);
        return docs.stream().map(mediaMapper::toResponse).toList();
    }

    @Override
    public Page<MediaResponse> listAuthorizedMedia(String userId, String callerUserId, String role,
                                                   MediaDomain domain, Pageable pageable) {
        authorizationService.verifyCanAccessUserMedia(userId, callerUserId, role);
        Page<MediaDocument> page = domain != null
                ? mediaRepository.findByUserIdAndDomainAndDeletedAtIsNull(userId, domain.normalizeForPersistence(), pageable)
                : mediaRepository.findByUserIdAndDeletedAtIsNull(userId, pageable);
        return page.map(mediaMapper::toResponse);
    }

    @Override
    public MediaResponse cloneMediaInternal(
            String sourceMediaId,
            String targetUserId,
            MediaDomain targetDomain,
            String targetEntityRefId,
            String targetEntityName,
            ClassificationTag requestedTag,
            String uploaderUserId,
            String uploaderName,
            UploaderRole uploaderRole) {
        return lifecycleService.cloneMedia(sourceMediaId, targetUserId, targetDomain, targetEntityRefId,
                targetEntityName, requestedTag, uploaderUserId, uploaderName, uploaderRole);
    }

    @Override
    public long purgeAllUserMediaInternal(String userId) {
        return lifecycleService.purgeAllUserMedia(userId);
    }

    @Override
    public HealthResponse getHealth() {
        return new HealthResponse("UP");
    }

    private MediaDocument findActiveOrRecycledMedia(String mediaId) {
        MediaDocument mediaDoc = mediaRepository.findById(mediaId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found: " + mediaId));
        if (mediaDoc.isPermanentlyDeleted()) {
            throw new ResourceNotFoundException("Media has been permanently deleted: " + mediaId);
        }
        return mediaDoc;
    }
}
