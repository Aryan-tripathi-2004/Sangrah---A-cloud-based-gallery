package com.example.Media.application.service.interfaces;

import com.example.Media.api.dto.response.BulkPermanentDeleteResponse;
import com.example.Media.api.dto.response.MediaDeleteResponse;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploaderRole;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Transactional persistence lifecycle collaborator handling deduplication,
 * quota enforcement, soft-delete, same-day restore, permanent purge, and reclassification.
 */
public interface IMediaStorageLifecycleService {

    MediaResponse uploadAndPersist(
            String userId,
            MediaDomain domain,
            String entityRefId,
            MultipartFile file,
            String entityName,
            String uploaderUserId,
            String uploaderName,
            UploaderRole uploaderRole,
            List<String> customTags,
            ClassificationTag classificationTag);

    MediaDeleteResponse softDelete(String mediaId, String callerUserId, String role, String deletedByName);

    MediaDeleteResponse softDeleteBulk(List<String> mediaIds, String callerUserId, String role);

    MediaResponse restore(String mediaId, String callerUserId, String role);

    MediaDeleteResponse permanentlyDelete(String mediaId, String callerUserId, String role);

    BulkPermanentDeleteResponse permanentlyDeleteBulk(List<String> mediaIds, String callerUserId, String role);

    void reclassify(
            String mediaId,
            MediaDomain domain,
            String entityRefId,
            String entityName,
            ClassificationTag classificationTag,
            String ownerUserId);

    MediaResponse cloneMedia(
            String sourceMediaId,
            String targetUserId,
            MediaDomain targetDomain,
            String targetEntityRefId,
            String targetEntityName,
            ClassificationTag requestedTag,
            String uploaderUserId,
            String uploaderName,
            UploaderRole uploaderRole);

    long purgeAllUserMedia(String userId);
}
