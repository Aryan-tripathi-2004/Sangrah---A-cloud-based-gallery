package com.example.Media.application.service.interfaces;

import com.example.Media.infrastructure.persistence.document.MediaDocument;

/**
 * Single source of truth for media authorization (BOLA / RBAC) and Recycle Bin eligibility rules.
 */
public interface IMediaAuthorizationService {

    boolean isTrustedAdminOrSystem(String callerUserId, String role);

    boolean isTrustedAdmin(String role);

    void verifyCanRead(MediaDocument mediaDoc, String callerUserId, String role);

    void verifyCanModifyOrDelete(MediaDocument mediaDoc, String callerUserId, String role);

    void verifyCanAccessUserMedia(String targetUserId, String callerUserId, String role);

    void verifyCanViewUsage(String targetUserId, String callerUserId, String role);

    void verifyCanViewLedger(String headerUserId, String role);

    void verifySameDayRestoreWindow(MediaDocument mediaDoc);

    default void verifySameDayTrashWindow(MediaDocument mediaDoc, String actionDescription) {
        verifySameDayRestoreWindow(mediaDoc);
    }
}
