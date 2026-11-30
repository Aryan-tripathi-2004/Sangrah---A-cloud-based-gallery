package com.example.Media.application.service.interfaces;

import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;

/**
 * Contract for canonical media domain normalization, classification tag resolution,
 * default container naming, and safe filename sanitization.
 */
public interface IMediaDomainClassifier {

    MediaDomain normalizeDomain(MediaDomain domain);

    ClassificationTag resolveClassificationTag(MediaDomain domain, ClassificationTag requestedTag);

    String resolveDefaultEntityName(ClassificationTag tag, MediaDomain canonicalDomain, String requestedEntityName);

    String sanitizeFileName(String rawFileName);
}
