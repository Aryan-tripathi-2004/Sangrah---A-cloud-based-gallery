package com.example.Auth.shared.util;

import com.example.Auth.shared.exception.DomainValidationException;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared validation and canonical normalization rules for unique user handles.
 */
public final class UsernameValidator {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]{3,24}$");

    private static final Set<String> RESERVED_USERNAMES = Set.of(
            "admin", "administrator", "support", "sangrah", "system", "root",
            "api", "auth", "login", "signup", "register", "events", "gallery",
            "billing", "requests", "notifications", "settings", "profile", "about", "u"
    );

    private UsernameValidator() {}

    public static String normalizeAndValidate(String rawUsername) {
        if (rawUsername == null || rawUsername.isBlank()) {
            throw new DomainValidationException("Username is required");
        }
        String trimmed = rawUsername.trim();
        if (!USERNAME_PATTERN.matcher(trimmed).matches()) {
            throw new DomainValidationException(
                    "Username must be 3-24 characters using letters, numbers, '.', '_', or '-'");
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (RESERVED_USERNAMES.contains(lower)) {
            throw new DomainValidationException("Username '" + trimmed + "' is reserved");
        }
        return trimmed;
    }

    public static boolean isValidFormatAndUnreserved(String rawUsername) {
        if (rawUsername == null || rawUsername.isBlank()) {
            return false;
        }
        String trimmed = rawUsername.trim();
        return USERNAME_PATTERN.matcher(trimmed).matches()
                && !RESERVED_USERNAMES.contains(trimmed.toLowerCase(Locale.ROOT));
    }

    public static String toLowerKey(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }
}
