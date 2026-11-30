package com.example.Media.application.service.impl;

import com.example.Media.application.service.interfaces.IMediaDomainClassifier;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import org.springframework.stereotype.Service;

/**
 * Centralizes domain normalization (routing EVENT_COVER under EVENTS + EVENT_COVER tag),
 * category naming, and header-safe filename sanitization.
 */
@Service
public class MediaDomainClassifierImpl implements IMediaDomainClassifier {

    private static final int MAX_FILENAME_LENGTH = 255;

    @Override
    public MediaDomain normalizeDomain(MediaDomain domain) {
        return domain != null ? domain.normalizeForPersistence() : MediaDomain.GALLERY;
    }

    @Override
    public ClassificationTag resolveClassificationTag(MediaDomain domain, ClassificationTag requestedTag) {
        if (domain == MediaDomain.EVENT_COVER || requestedTag == ClassificationTag.EVENT_COVER) {
            return ClassificationTag.EVENT_COVER;
        }
        if (requestedTag != null) {
            return requestedTag;
        }
        return switch (normalizeDomain(domain)) {
            case EVENTS -> ClassificationTag.EVENT_MEDIA;
            case PROFILE_PICTURE, PROFILE_AVATAR -> ClassificationTag.PROFILE_PICTURE;
            case MESSAGING -> ClassificationTag.MESSAGING_MEDIA;
            case GALLERY, EVENT_COVER -> ClassificationTag.GALLERY_MEDIA;
        };
    }

    @Override
    public String resolveDefaultEntityName(ClassificationTag tag, MediaDomain canonicalDomain, String requestedEntityName) {
        if (requestedEntityName != null && !requestedEntityName.isBlank()) {
            return requestedEntityName.trim();
        }
        if (canonicalDomain == MediaDomain.MESSAGING || tag == ClassificationTag.MESSAGING_MEDIA) {
            return "Messaging";
        }
        if (tag == ClassificationTag.PROFILE_PICTURE) {
            return "Profile Pictures";
        }
        if (tag == ClassificationTag.GALLERY_MEDIA) {
            return "Gallery";
        }
        return "Events";
    }

    @Override
    public String sanitizeFileName(String rawFileName) {
        if (rawFileName == null || rawFileName.isBlank()) {
            return "media_file";
        }
        String baseName = rawFileName
                .replace('\\', '/')
                .substring(rawFileName.replace('\\', '/').lastIndexOf('/') + 1);
        String cleaned = baseName
                .replaceAll("[\\r\\n\\t\\p{Cntrl}\"]", "")
                .trim();
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return "media_file";
        }
        return cleaned.length() > MAX_FILENAME_LENGTH
                ? cleaned.substring(0, MAX_FILENAME_LENGTH)
                : cleaned;
    }
}
