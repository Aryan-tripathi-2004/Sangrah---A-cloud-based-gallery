package com.example.Media.shared.enums;

/**
 * Represents the business domain to which a media asset belongs.
 * Standardizes PROFILE_PICTURE across the platform while supporting PROFILE_AVATAR as legacy alias.
 */
public enum MediaDomain {

    /** Media belonging to a user's personal photo/video gallery. */
    GALLERY,

    /** Media attached to event-related content (cover photos, attachments, etc.). */
    EVENTS,
    
    /** Legacy alias for event cover photos; new uploads are normalized to EVENTS with EVENT_COVER tag. */
    @Deprecated(forRemoval = false)
    EVENT_COVER,

    /** Media used as a user's profile picture. */
    PROFILE_PICTURE,

    /** Legacy alias for PROFILE_PICTURE. */
    @Deprecated(forRemoval = false)
    PROFILE_AVATAR,

    /** Media sent or received within the messaging feature. */
    MESSAGING;

    /**
     * Normalize legacy storage domain aliases so new uploads persist under canonical domains
     * while historical documents continue to deserialize cleanly.
     */
    public MediaDomain normalizeForPersistence() {
        if (this == EVENT_COVER) {
            return EVENTS;
        }
        if (this == PROFILE_AVATAR) {
            return PROFILE_PICTURE;
        }
        return this;
    }

    public static MediaDomain fromString(String domainStr) {
        if (domainStr == null) return GALLERY;
        String upper = domainStr.trim().toUpperCase();
        if ("PROFILE_PICTURE".equals(upper) || "PROFILE_PICTURES".equals(upper) || "PROFILE_AVATAR".equals(upper)) {
            return PROFILE_PICTURE;
        }
        try {
            return MediaDomain.valueOf(upper);
        } catch (IllegalArgumentException e) {
            return GALLERY;
        }
    }

    public boolean isProfilePicture() {
        return this == PROFILE_PICTURE || this == PROFILE_AVATAR;
    }
}
