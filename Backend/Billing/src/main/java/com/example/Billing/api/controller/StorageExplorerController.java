package com.example.Billing.api.controller;

import com.example.Billing.api.dto.response.ActionMessageResponse;
import com.example.Billing.api.dto.response.explorer.ExplorerMediaItemDTO;
import com.example.Billing.api.dto.response.explorer.StorageExplorerOverviewResponse;
import com.example.Billing.api.resolver.CurrentUserId;
import com.example.Billing.application.service.interfaces.IStorageExplorerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/billing/dashboard/explorer")
@RequiredArgsConstructor
@Tag(name = "Storage Explorer", description = "Folder Navigation, Media Search, and Recycle Bin Lifecycle")
public class StorageExplorerController {

    private final IStorageExplorerService explorerService;

    @GetMapping
    @Operation(summary = "Get Storage Explorer overview and folder tree")
    public ResponseEntity<StorageExplorerOverviewResponse> getExplorerOverview(
            @CurrentUserId String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate) {
        return ResponseEntity.ok(explorerService.getExplorerOverview(userId, startDate, endDate));
    }

    @GetMapping("/items")
    @Operation(summary = "Get paginated media items inside a selected folder")
    public ResponseEntity<Page<ExplorerMediaItemDTO>> getFolderItems(
            @CurrentUserId String userId,
            @RequestParam(defaultValue = "ALL") String folderType,
            @RequestParam(required = false) String folderRefId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @PageableDefault(size = 20) Pageable pageable,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String mediaType,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) Long minSize,
            @RequestParam(required = false) Long maxSize) {
        return ResponseEntity.ok(explorerService.getFolderItems(
                userId, folderType, folderRefId, startDate, endDate, pageable,
                search, mediaType, tag, minSize, maxSize));
    }

    @PostMapping("/restore/{mediaId}")
    @Operation(summary = "Restore soft-deleted file before 11:55 PM batch purge")
    public ResponseEntity<ActionMessageResponse> restoreMedia(
            @CurrentUserId String userId,
            @PathVariable String mediaId) {
        explorerService.restoreMedia(userId, mediaId);
        return ResponseEntity.ok(new ActionMessageResponse("Media successfully restored from Recycle Bin"));
    }

    @DeleteMapping("/permanent/{mediaId}")
    @Operation(summary = "Permanently purge soft-deleted file before 11:55 PM")
    public ResponseEntity<ActionMessageResponse> permanentlyDeleteMedia(
            @CurrentUserId String userId,
            @PathVariable String mediaId) {
        explorerService.permanentlyDeleteMedia(userId, mediaId);
        return ResponseEntity.ok(new ActionMessageResponse("Media permanently deleted"));
    }
}
