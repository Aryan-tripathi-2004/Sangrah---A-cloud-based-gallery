package com.example.Media.application.service.impl;

import com.example.Media.application.service.interfaces.IMediaAuthorizationService;
import com.example.Media.config.InternalServiceAuthFilter;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.exception.DomainValidationException;
import com.example.Media.shared.exception.PurgeWindowActiveException;
import com.example.Media.shared.util.PurgeWindowGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Set;

/**
 * Enforces strict BOLA ownership, exact role checks (zero substring matching),
 * internal token verification for SYSTEM callers, and same-day Recycle Bin restore windows.
 */
@Slf4j
@Service
public class MediaAuthorizationServiceImpl implements IMediaAuthorizationService {

    private static final Set<String> ADMIN_ROLES = Set.of("ADMIN", "ROLE_ADMIN");
    private static final Set<String> SYSTEM_ROLES = Set.of("SYSTEM", "ROLE_SYSTEM", "INTERNAL", "ROLE_INTERNAL");

    private final PurgeWindowGuard purgeWindowGuard;

    public MediaAuthorizationServiceImpl() {
        this(new PurgeWindowGuard("Asia/Kolkata"));
    }

    @Autowired
    public MediaAuthorizationServiceImpl(PurgeWindowGuard purgeWindowGuard) {
        this.purgeWindowGuard = purgeWindowGuard;
    }

    @Override
    public boolean isTrustedAdmin(String role) {
        if (role == null || role.isBlank()) {
            return false;
        }
        return ADMIN_ROLES.contains(role.trim().toUpperCase(Locale.ROOT));
    }

    @Override
    public boolean isTrustedAdminOrSystem(String callerUserId, String role) {
        if (isTrustedAdmin(role)) {
            return true;
        }
        boolean claimsSystem = (callerUserId != null && "SYSTEM".equalsIgnoreCase(callerUserId.trim()))
                || (role != null && SYSTEM_ROLES.contains(role.trim().toUpperCase(Locale.ROOT)));
        if (!claimsSystem) {
            return false;
        }
        return hasVerifiedInternalTokenIfWebRequest();
    }

    @Override
    public void verifyCanRead(MediaDocument mediaDoc, String callerUserId, String role) {
        if (isTrustedAdminOrSystem(callerUserId, role)) {
            return;
        }
        if (callerUserId == null || callerUserId.isBlank()) {
            throw new SecurityException("Access denied: Authentication required to access media");
        }
        if (callerUserId.equals(mediaDoc.getUserId()) || callerUserId.equals(mediaDoc.getUploaderUserId())) {
            return;
        }

        // Public profile pictures and event covers may be rendered by other authenticated users;
        // private gallery items, messaging attachments, and raw event items remain BOLA-restricted.
        boolean isSharedVisualAsset = mediaDoc.getDomain() == MediaDomain.PROFILE_PICTURE
                || mediaDoc.getDomain() == MediaDomain.PROFILE_AVATAR
                || mediaDoc.getDomain() == MediaDomain.EVENT_COVER
                || mediaDoc.getClassificationTag() == ClassificationTag.PROFILE_PICTURE
                || mediaDoc.getClassificationTag() == ClassificationTag.EVENT_COVER;
        if (isSharedVisualAsset && mediaDoc.isActive()) {
            return;
        }

        log.warn("[BOLA Block] Caller {} denied read access to media {} owned by {}",
                callerUserId, mediaDoc.getId(), mediaDoc.getUserId());
        throw new SecurityException("Access denied: You do not have permission to access this media resource");
    }

    @Override
    public void verifyCanModifyOrDelete(MediaDocument mediaDoc, String callerUserId, String role) {
        if (isTrustedAdminOrSystem(callerUserId, role)) {
            return;
        }
        if (callerUserId == null || callerUserId.isBlank() || mediaDoc.getUserId() == null || !callerUserId.equals(mediaDoc.getUserId())) {
            log.warn("[BOLA Block] Caller {} denied mutation access to media {} owned by {}",
                    callerUserId, mediaDoc.getId(), mediaDoc.getUserId());
            throw new SecurityException("Access denied: You do not own this media resource");
        }
    }

    @Override
    public void verifyCanAccessUserMedia(String targetUserId, String callerUserId, String role) {
        if (isTrustedAdminOrSystem(callerUserId, role)) {
            return;
        }
        if (callerUserId == null || callerUserId.isBlank() || !callerUserId.equals(targetUserId)) {
            throw new SecurityException("Access denied: You can only query your own media list");
        }
    }

    @Override
    public void verifyCanViewUsage(String targetUserId, String callerUserId, String role) {
        if (isTrustedAdminOrSystem(callerUserId, role)) {
            return;
        }
        if (callerUserId == null || callerUserId.isBlank() || !callerUserId.equals(targetUserId)) {
            throw new SecurityException("Access denied: You cannot view storage metrics of another user");
        }
    }

    @Override
    public void verifyCanViewLedger(String headerUserId, String role) {
        if (isTrustedAdminOrSystem(headerUserId, role)) {
            return;
        }
        if (headerUserId == null || headerUserId.isBlank()) {
            throw new SecurityException("Access denied: Authentication required for storage ledger");
        }
        throw new SecurityException("Access denied: Storage ledger is restricted to internal services and administrators");
    }

    @Override
    public void verifySameDayRestoreWindow(MediaDocument mediaDoc) {
        verifySameDayTrashWindow(mediaDoc, "restored");
    }

    @Override
    public void verifySameDayTrashWindow(MediaDocument mediaDoc, String actionDescription) {
        if (mediaDoc.isPermanentlyDeleted() || mediaDoc.getStorageKey() == null) {
            throw new DomainValidationException(
                    "Media has already been permanently deleted and cannot be " + actionDescription);
        }
        if (!mediaDoc.isDeleted() || mediaDoc.getDeletedAt() == null) {
            return;
        }
        ZoneId zone = purgeWindowGuard.getAppZone();
        LocalDate deletedDate = LocalDate.ofInstant(mediaDoc.getDeletedAt(), zone);
        LocalDate today = purgeWindowGuard.currentLocalDate();
        if (!deletedDate.equals(today)) {
            throw new DomainValidationException(
                    "Recovery window expired: deleted media can only be restored or permanently deleted "
                            + "on the same calendar day before the 11:55 PM nightly purge.");
        }
        if (purgeWindowGuard.isInNightlyPurgeWindow()) {
            throw new PurgeWindowActiveException(
                    "Same-day trash cutoff reached during the 11:55 PM - 12:00 AM IST nightly purge. "
                            + "Deleted media cannot be " + actionDescription + " after 11:55 PM IST.",
                    purgeWindowGuard.nextMidnightResumption());
        }
    }

    private boolean hasVerifiedInternalTokenIfWebRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            return Boolean.TRUE.equals(
                    servletAttrs.getRequest().getAttribute(InternalServiceAuthFilter.VALID_INTERNAL_TOKEN_ATTR));
        }
        // Outside an active Servlet request (internal scheduled jobs/unit calls), no HTTP spoofing vector exists
        return true;
    }
}
