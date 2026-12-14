package com.example.Billing.api.controller;

import com.example.Billing.api.dto.response.activity.ActivityLogResponse;
import com.example.Billing.api.resolver.CurrentUserId;
import com.example.Billing.application.service.interfaces.IActivityLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/billing/dashboard/activity")
@RequiredArgsConstructor
@Tag(name = "Activity Logs", description = "Unified Storage & Event Audit Activity Timeline")
public class ActivityLogController {

    private final IActivityLogService activityLogService;

    @GetMapping
    @Operation(summary = "Get paginated unified activity logs with dynamic summary strip")
    public ResponseEntity<ActivityLogResponse> getActivityLogs(
            @CurrentUserId String userId,
            @RequestParam(defaultValue = "ALL") String filterPill,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @PageableDefault(size = 20) Pageable pageable,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String eventId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String actorUserId) {
        return ResponseEntity.ok(activityLogService.getActivityLogs(
                userId, filterPill, startDate, endDate, pageable, search, eventId, action, actorUserId));
    }
}
