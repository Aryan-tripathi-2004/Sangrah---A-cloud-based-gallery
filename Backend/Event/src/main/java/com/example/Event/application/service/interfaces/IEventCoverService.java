package com.example.Event.application.service.interfaces;

import org.springframework.web.multipart.MultipartFile;

/**
 * Single-responsibility service managing Event cover image lifecycle and orphan compensation.
 */
public interface IEventCoverService {

    String uploadCover(String eventId, String eventTitle, MultipartFile coverMedia, String ownerUserId);

    void compensateCoverUpload(String mediaId, String ownerUserId, boolean persistOrphanLogOnFailure, String eventId);

    void deleteOldCoverIfReplaced(String eventId, String ownerUserId, String oldMediaId, String newMediaId);
}
