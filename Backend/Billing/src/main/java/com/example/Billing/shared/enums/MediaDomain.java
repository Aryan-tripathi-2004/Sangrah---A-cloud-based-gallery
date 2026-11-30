package com.example.Billing.shared.enums;

public enum MediaDomain {
    GALLERY,
    EVENTS,
    @Deprecated(forRemoval = false)
    EVENT_COVER, // legacy alias; new covers use EVENTS + EVENT_COVER classificationTag
    PROFILE_PICTURE,
    @Deprecated(forRemoval = false)
    PROFILE_AVATAR, // legacy alias
    MESSAGING;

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

    public boolean isEventDomain() {
        return this == EVENTS || this == EVENT_COVER;
    }
}
