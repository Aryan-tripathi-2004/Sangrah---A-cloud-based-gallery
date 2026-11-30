package com.example.Media.api.controller;

import com.example.Media.api.annotation.CurrentUserId;
import com.example.Media.api.dto.request.CreateTagRequest;
import com.example.Media.api.dto.request.UpdateMediaTagsRequest;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.api.dto.response.MediaTagResponse;
import com.example.Media.application.service.interfaces.IMediaTagService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1/media")
@RequiredArgsConstructor
public class MediaTagController {

    private final IMediaTagService mediaTagService;

    @GetMapping("/tags")
    @Operation(summary = "List all custom tags for current user")
    public ResponseEntity<List<MediaTagResponse>> listTags(@CurrentUserId String userId) {
        return ResponseEntity.ok(mediaTagService.listUserTags(userId));
    }

    @PostMapping("/tags")
    @Operation(summary = "Create custom tag definition for user")
    public ResponseEntity<MediaTagResponse> createTag(
            @CurrentUserId String userId,
            @Valid @RequestBody CreateTagRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mediaTagService.createTag(userId, request));
    }

    @DeleteMapping("/tags/{tagName}")
    @Operation(summary = "Delete tag definition for user")
    public ResponseEntity<Void> deleteTag(
            @CurrentUserId String userId,
            @PathVariable String tagName) {
        mediaTagService.deleteTag(userId, tagName);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{mediaId}/tags")
    @Operation(summary = "Assign or update custom tags on a media asset")
    public ResponseEntity<MediaResponse> assignTags(
            @CurrentUserId String userId,
            @PathVariable String mediaId,
            @Valid @RequestBody UpdateMediaTagsRequest request) {
        return ResponseEntity.ok(mediaTagService.assignTagsToMedia(mediaId, userId, request));
    }

    @DeleteMapping("/{mediaId}/tags/{tagName}")
    @Operation(summary = "Remove custom tag from a media asset")
    public ResponseEntity<MediaResponse> removeTag(
            @CurrentUserId String userId,
            @PathVariable String mediaId,
            @PathVariable String tagName) {
        return ResponseEntity.ok(mediaTagService.removeTagFromMedia(mediaId, userId, tagName));
    }
}
