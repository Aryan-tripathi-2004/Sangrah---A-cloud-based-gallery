package com.example.Auth.application.service.impl;

import com.example.Auth.infrastructure.persistence.document.UserDocument;
import com.example.Auth.infrastructure.persistence.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Safely backfills unique usernames and private-by-default flags on legacy user documents
 * created before unique usernames were required at registration.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserMigrationRunner implements ApplicationRunner {

    private final UserRepository userRepository;

    @Override
    public void run(ApplicationArguments args) {
        int page = 0;
        int updated = 0;
        Page<UserDocument> batch;
        do {
            batch = userRepository.findAll(PageRequest.of(page, 200, Sort.by(Sort.Direction.ASC, "id")));
            for (UserDocument user : batch.getContent()) {
                boolean dirty = false;
                if (user.getIsProfilePublic() == null) {
                    user.setIsProfilePublic(false);
                    dirty = true;
                }
                if (user.getUsername() == null || user.getUsername().isBlank() || user.getUsernameLower() == null) {
                    String generated = generateUniqueUsername(user);
                    user.setUsername(generated);
                    user.setUsernameLower(generated.toLowerCase(Locale.ROOT));
                    dirty = true;
                }
                if (dirty) {
                    userRepository.save(user);
                    updated++;
                }
            }
            page++;
        } while (batch.hasNext());
        if (updated > 0) {
            log.info("[Auth Migration] Backfilled username/privacy metadata on {} legacy user(s)", updated);
        }
    }

    private String generateUniqueUsername(UserDocument user) {
        String source = (user.getDisplayName() != null && !user.getDisplayName().isBlank())
                ? user.getDisplayName()
                : (user.getEmail() != null && user.getEmail().contains("@")
                ? user.getEmail().substring(0, user.getEmail().indexOf('@'))
                : "user");

        String cleaned = source.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9._-]", "_")
                .replaceAll("_+", "_");
        if (cleaned.length() > 16) {
            cleaned = cleaned.substring(0, 16);
        }
        if (cleaned.length() < 3) {
            cleaned = "user_" + cleaned;
        }
        if (!userRepository.existsByUsernameLower(cleaned)) {
            return cleaned;
        }
        String suffix = user.getId() != null && user.getId().length() >= 4
                ? user.getId().substring(user.getId().length() - 4).toLowerCase(Locale.ROOT)
                : String.valueOf(System.currentTimeMillis() % 10000);
        String candidate = cleaned + "_" + suffix;
        int counter = 1;
        while (userRepository.existsByUsernameLower(candidate)) {
            candidate = cleaned + "_" + suffix + counter++;
        }
        return candidate;
    }
}
