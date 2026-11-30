package com.example.Media.application.service.impl;

import com.example.Media.api.dto.request.CreateTagRequest;
import com.example.Media.api.dto.request.UpdateMediaTagsRequest;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.api.dto.response.MediaTagResponse;
import com.example.Media.application.service.interfaces.IMediaTagService;
import com.example.Media.infrastructure.mapper.MediaMapper;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.infrastructure.persistence.document.MediaTagDocument;
import com.example.Media.infrastructure.persistence.document.StorageUsageLedgerDocument;
import com.example.Media.infrastructure.persistence.repository.MediaRepository;
import com.example.Media.infrastructure.persistence.repository.MediaTagRepository;
import com.example.Media.infrastructure.persistence.repository.StorageUsageLedgerRepository;
import com.example.Media.shared.exception.DomainValidationException;
import com.example.Media.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class MediaTagServiceImpl implements IMediaTagService {

    private final MediaTagRepository tagRepository;
    private final MediaRepository mediaRepository;
    private final StorageUsageLedgerRepository ledgerRepository;
    private final MediaMapper mediaMapper;

    @Override
    public List<MediaTagResponse> listUserTags(String userId) {
        return mediaMapper.toTagResponseList(tagRepository.findByUserId(userId));
    }

    @Override
    public MediaTagResponse createTag(String userId, CreateTagRequest request) {
        String cleanName = request.name().trim();
        if (cleanName.isBlank()) {
            throw new DomainValidationException("Tag name must not be blank");
        }
        if (tagRepository.existsByUserIdAndName(userId, cleanName)) {
            throw new DomainValidationException("Tag with name '" + cleanName + "' already exists");
        }

        MediaTagDocument doc = MediaTagDocument.builder()
                .userId(userId)
                .name(cleanName)
                .color(request.color() != null && !request.color().isBlank() ? request.color().trim() : "#18181b")
                .createdAt(Instant.now())
                .build();

        return mediaMapper.toTagResponse(tagRepository.save(doc));
    }

    @Override
    public void deleteTag(String userId, String tagName) {
        String cleanName = tagName != null ? tagName.trim() : "";
        if (!cleanName.isBlank()) {
            tagRepository.deleteByUserIdAndName(userId, cleanName);
        }
    }

    @Override
    public MediaResponse assignTagsToMedia(String mediaId, String userId, UpdateMediaTagsRequest request) {
        MediaDocument mediaDoc = loadOwnedActiveMedia(mediaId, userId);

        Set<String> sanitizedTags = new LinkedHashSet<>();
        if (request.tags() != null) {
            for (String raw : request.tags()) {
                if (raw != null && !raw.trim().isBlank()) {
                    sanitizedTags.add(raw.trim());
                }
            }
        }
        List<String> tags = new ArrayList<>(sanitizedTags);

        mediaDoc.setCustomTags(tags);
        mediaDoc.setUpdatedAt(Instant.now());
        mediaRepository.save(mediaDoc);

        for (String tagName : tags) {
            if (!tagRepository.existsByUserIdAndName(userId, tagName)) {
                tagRepository.save(MediaTagDocument.builder()
                        .userId(userId)
                        .name(tagName)
                        .color("#18181b")
                        .createdAt(Instant.now())
                        .build());
            }
        }

        syncLedgerTags(mediaId, tags);
        return mediaMapper.toResponse(mediaDoc);
    }

    @Override
    public MediaResponse removeTagFromMedia(String mediaId, String userId, String tagName) {
        MediaDocument mediaDoc = loadOwnedActiveMedia(mediaId, userId);

        if (mediaDoc.getCustomTags() != null && tagName != null) {
            String target = tagName.trim();
            List<String> tags = new ArrayList<>(mediaDoc.getCustomTags());
            tags.removeIf(t -> t.equalsIgnoreCase(target));
            mediaDoc.setCustomTags(tags);
            mediaDoc.setUpdatedAt(Instant.now());
            mediaRepository.save(mediaDoc);
            syncLedgerTags(mediaId, tags);
        }

        return mediaMapper.toResponse(mediaDoc);
    }

    private MediaDocument loadOwnedActiveMedia(String mediaId, String userId) {
        MediaDocument mediaDoc = mediaRepository.findById(mediaId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found: " + mediaId));
        if (userId == null || !userId.equals(mediaDoc.getUserId())) {
            throw new SecurityException("Access denied: You do not own this media resource");
        }
        if (mediaDoc.isDeleted() || mediaDoc.isPermanentlyDeleted()) {
            throw new DomainValidationException("Cannot update tags on deleted media");
        }
        return mediaDoc;
    }

    private void syncLedgerTags(String mediaId, List<String> tags) {
        List<StorageUsageLedgerDocument> entries = ledgerRepository.findByDomainRefId(mediaId);
        if (!entries.isEmpty()) {
            for (StorageUsageLedgerDocument entry : entries) {
                entry.setCustomTags(tags);
            }
            ledgerRepository.saveAll(entries);
        }
    }
}
