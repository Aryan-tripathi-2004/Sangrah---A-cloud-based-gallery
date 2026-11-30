package com.example.Media.shared.enums;

/**
 * Storage classification tag for platform media assets.
 * Strict Rule: Event covers carry EVENT_COVER and regular event assets carry EVENT_MEDIA;
 * both belong to the top-level Events category.
 */
public enum ClassificationTag {
    GALLERY_MEDIA,
    EVENT_MEDIA,
    EVENT_COVER,
    PROFILE_PICTURE,
    MESSAGING_MEDIA
}
