package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.activity.ActivityLogResponse;
import com.example.Billing.application.service.interfaces.IActivityLogService;
import com.example.Billing.infrastructure.client.EventServiceClient;
import com.example.Billing.infrastructure.client.MediaServiceClient;
import com.example.Billing.infrastructure.client.UserIntegrationService;
import com.example.Billing.infrastructure.client.dto.EventActivityLogDTO;
import com.example.Billing.infrastructure.client.dto.EventInternalDetailDTO;
import com.example.Billing.infrastructure.client.dto.MediaActivityEntryDTO;
import com.example.Billing.infrastructure.client.dto.SpringPageDTO;
import com.example.Billing.infrastructure.mapper.ActivityLogMapper;
import com.example.Billing.shared.enums.ClassificationTag;
import com.example.Billing.shared.enums.MediaDomain;
import com.example.Billing.shared.exception.BillingProcessingException;
import com.example.Billing.shared.util.BillingCalculator;
import com.example.Billing.shared.util.PaginationUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Unifies MediaService MongoDB-projected activity streams with EventService audit events,
 * sanitizes identity leakage, enriches live Auth profiles per request, and maps via ActivityLogMapper.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ActivityLogServiceImpl implements IActivityLogService {

    private static final int MEDIA_ACTIVITY_BATCH_SIZE = 200;
    private static final int MAX_ACTIVITY_PAGES = 20;
    private static final int EVENT_ACTIVITY_BATCH_SIZE = 100;
    private static final int USER_EVENTS_BATCH_SIZE = 100;

    @Value("${billing.event-service.max-user-event-pages:50}")
    private int maxUserEventPages = 50;

    private static final Set<String> USER_IDENTITY_DETAIL_ACTIONS = Set.of(
            "COLLABORATOR_ADDED",
            "COLLABORATOR_REMOVED",
            "PERMISSIONS_UPDATED",
            "GUEST_ADDED",
            "GUEST_REMOVED"
    );
    private static final Pattern EMAIL_PATTERN = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern OBJECT_ID_PATTERN = Pattern.compile("\\b[0-9a-fA-F]{24}\\b");

    private final MediaServiceClient mediaServiceClient;
    private final EventServiceClient eventServiceClient;
    private final UserIntegrationService userIntegrationService;
    private final ActivityLogMapper activityLogMapper;
    private final BillingCalculator calculator;

    @Override
    public ActivityLogResponse getActivityLogs(
            String userId,
            String filterPill,
            Instant startDate,
            Instant endDate,
            Pageable pageable,
            String search,
            String eventId,
            String action,
            String actorUserId) {

        Pageable bounded = PaginationUtils.clamp(pageable, PaginationUtils.DEFAULT_PAGE_SIZE, PaginationUtils.MAX_PAGE_SIZE);
        String scopedEventId = (eventId != null && !eventId.isBlank()) ? eventId.trim() : null;
        Instant periodStart = startDate != null ? startDate : calculator.getCurrentMonthStart();
        Instant periodEnd = endDate != null ? endDate : Instant.now();
        String pill = filterPill != null ? filterPill.trim().toUpperCase(Locale.ROOT) : "ALL";

        log.info("Fetching Activity Logs | user: {} | pill: {} | eventId: {} | action: {} | actorUserId: {} | period: {} to {}",
                userId, pill, scopedEventId, action, actorUserId, periodStart, periodEnd);

        Map<String, String> eventTitles = loadEventTitles(userId);
        List<MediaActivityEntryDTO> mediaEntries = fetchMediaActivities(userId, periodStart, periodEnd, scopedEventId);

        SummaryAccumulator summaryAcc = new SummaryAccumulator();
        List<ActivityLogResponse.ActivityLogItemDTO> combinedItems = new ArrayList<>();
        Set<String> uploadedMediaIds = new HashSet<>();
        Map<String, UserIntegrationService.UserProfileDTO> requestProfiles = new HashMap<>();

        for (MediaActivityEntryDTO entry : mediaEntries) {
            boolean isUpload = entry.action() != null && entry.action().contains("UPLOAD");
            summaryAcc.recordMediaEntry(entry, isUpload);
            if (isUpload && entry.domainRefId() != null && !entry.domainRefId().isBlank()) {
                uploadedMediaIds.add(entry.domainRefId());
            }

            String entityLabel = resolveMediaEntityLabel(entry, eventTitles);
            String details = buildMediaDetails(entry, entityLabel);
            UserIntegrationService.UserProfileDTO actorProfile =
                    userIntegrationService.resolveUser(entry.actorUserId(), entry.actorName(), requestProfiles);

            combinedItems.add(activityLogMapper.fromMediaEntry(entry, actorProfile, entityLabel, details));
        }

        if (!shouldSkipEventLogs(pill)) {
            for (EventActivityLogDTO el : fetchAllEventActivities(userId, scopedEventId, periodStart, periodEnd)) {
                if (el.mediaId() != null && uploadedMediaIds.contains(el.mediaId())
                        && ("MEDIA_UPLOADED".equalsIgnoreCase(el.actionType()) || "COVER_UPLOADED".equalsIgnoreCase(el.actionType()))) {
                    continue;
                }
                boolean isCoverEventLog = el.actionType() != null && el.actionType().toUpperCase(Locale.ROOT).contains("COVER");
                summaryAcc.recordEventActivity(isCoverEventLog, el.signedSizeDeltaBytes());
                UserIntegrationService.UserProfileDTO actorProfile =
                        userIntegrationService.resolveUser(el.actorUserId(), el.actorName(), requestProfiles);
                String eventLabel = el.eventTitle() != null ? el.eventTitle() : "Event " + el.eventId();
                String sanitized = sanitizeActivityDetails(el.actionType(), el.details(), requestProfiles);
                combinedItems.add(activityLogMapper.fromEventLog(el, actorProfile, eventLabel, sanitized));
            }
        }

        List<ActivityLogResponse.ActorFilterOptionDTO> actors = extractActors(combinedItems);

        List<ActivityLogResponse.ActivityLogItemDTO> filtered = combinedItems.stream()
                .filter(item -> matchesPill(item, pill))
                .filter(item -> matchesAction(item, action))
                .filter(item -> matchesActor(item, actorUserId))
                .filter(item -> matchesSearch(item, search))
                .sorted(Comparator.comparing(ActivityLogResponse.ActivityLogItemDTO::timestamp,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        List<ActivityLogResponse.ActivityLogItemDTO> grouped = groupBulkMediaActivities(filtered);

        Page<ActivityLogResponse.ActivityLogItemDTO> pageResult = PaginationUtils.toPage(grouped, bounded);
        return ActivityLogResponse.builder()
                .summary(summaryAcc.build())
                .logs(pageResult.getContent())
                .actors(actors)
                .totalPages(Math.max(1, pageResult.getTotalPages()))
                .totalElements(pageResult.getTotalElements())
                .currentPage(pageResult.getNumber())
                .pageSize(pageResult.getSize())
                .hasMore(pageResult.hasNext())
                .build();
    }

    private List<MediaActivityEntryDTO> fetchMediaActivities(
            String userId, Instant start, Instant end, String eventId) {
        try {
            return SpringPageDTO.fetchAllPages(MAX_ACTIVITY_PAGES,
                    page -> mediaServiceClient.queryActivity(userId, start, end, "ALL", null, eventId, page, MEDIA_ACTIVITY_BATCH_SIZE));
        } catch (Exception e) {
            log.error("Failed to fetch activity projections from MediaService for user {}: {}", userId, e.getMessage(), e);
            throw new BillingProcessingException("Unable to retrieve activity logs from MediaService: " + e.getMessage(), e);
        }
    }

    private List<EventActivityLogDTO> fetchAllEventActivities(String userId, String eventId, Instant start, Instant end) {
        try {
            return SpringPageDTO.fetchAllPages(MAX_ACTIVITY_PAGES,
                    page -> eventServiceClient.getEventActivity(userId, eventId, start, end, page, EVENT_ACTIVITY_BATCH_SIZE));
        } catch (Exception e) {
            log.warn("Could not query EventService activity logs: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private Map<String, String> loadEventTitles(String userId) {
        Map<String, String> titles = new HashMap<>();
        try {
            List<EventInternalDetailDTO> events = SpringPageDTO.fetchAllPagesStrict(
                    maxUserEventPages,
                    "user events",
                    page -> eventServiceClient.getUserEvents(userId, page, USER_EVENTS_BATCH_SIZE));
            for (EventInternalDetailDTO ev : events) {
                if (ev != null && ev.id() != null && !ev.id().isBlank()) {
                    titles.put(ev.id(), ev.resolvedTitle());
                }
            }
        } catch (IllegalStateException ex) {
            log.error("Truncated user events fetch for activity titles (user {}): {}", userId, ex.getMessage());
            throw new BillingProcessingException(
                    "User event history exceeded configured fetch limit; unable to load complete event labels", ex);
        } catch (Exception ex) {
            log.warn("Could not query user events for titles: {}", ex.getMessage());
        }
        return titles;
    }

    private String resolveMediaEntityLabel(MediaActivityEntryDTO entry, Map<String, String> eventTitles) {
        if (entry.entityName() != null && !entry.entityName().isBlank()) {
            return entry.entityName();
        }
        if (entry.entityRefId() != null && eventTitles.containsKey(entry.entityRefId())) {
            return eventTitles.get(entry.entityRefId());
        }
        if ("EVENTS".equalsIgnoreCase(entry.category())) {
            return "Event " + entry.entityRefId();
        }
        if ("PROFILE_PICTURES".equalsIgnoreCase(entry.category())) {
            return "Profile Pictures";
        }
        return "Gallery";
    }

    private String buildMediaDetails(MediaActivityEntryDTO entry, String entityLabel) {
        String action = entry.action() != null ? entry.action() : "UPLOAD";
        String prefix = switch (action) {
            case "COVER_UPLOADED" -> "Cover photo uploaded for ";
            case "PERMANENT_DELETE" -> "Permanently purged from ";
            case "DELETE" -> "File moved to deleted media from ";
            default -> "File uploaded to ";
        };
        return prefix + entityLabel + (entry.entityRefId() != null ? " (" + entry.entityRefId() + ")" : "");
    }

    private boolean shouldSkipEventLogs(String pill) {
        return "GALLERY".equals(pill) || "PROFILE_PICTURES".equals(pill)
                || "PROFILE_PICTURE".equals(pill) || "PROFILE_AVATAR".equals(pill);
    }

    private boolean matchesPill(ActivityLogResponse.ActivityLogItemDTO item, String pill) {
        String act = item.action() != null ? item.action() : "";
        return switch (pill) {
            case "UPLOADS" -> act.contains("UPLOAD");
            case "DELETIONS" -> act.contains("DELETE");
            case "GALLERY" -> "GALLERY".equalsIgnoreCase(item.category());
            case "EVENTS" -> "EVENTS".equalsIgnoreCase(item.category());
            case "EVENT_COVERS", "EVENT_COVER", "COVERS" ->
                    "EVENT_COVER".equalsIgnoreCase(item.classificationTag()) || "COVER_UPLOADED".equalsIgnoreCase(act);
            case "PROFILE_PICTURES", "PROFILE_PICTURE", "PROFILE_AVATAR" -> "PROFILE_PICTURES".equalsIgnoreCase(item.category());
            default -> true;
        };
    }

    private List<ActivityLogResponse.ActorFilterOptionDTO> extractActors(List<ActivityLogResponse.ActivityLogItemDTO> items) {
        Map<String, String> byId = new LinkedHashMap<>();
        for (ActivityLogResponse.ActivityLogItemDTO item : items) {
            if (item.actorUserId() != null && !item.actorUserId().isBlank()) {
                byId.putIfAbsent(item.actorUserId(),
                        item.actorName() != null && !item.actorName().isBlank() ? item.actorName() : "Sangrah User");
            }
        }
        return byId.entrySet().stream()
                .map(e -> ActivityLogResponse.ActorFilterOptionDTO.builder()
                        .userId(e.getKey())
                        .displayName(e.getValue())
                        .build())
                .sorted(Comparator.comparing(ActivityLogResponse.ActorFilterOptionDTO::displayName,
                        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();
    }

    private boolean matchesAction(ActivityLogResponse.ActivityLogItemDTO item, String actionFilter) {
        if (actionFilter == null || actionFilter.isBlank() || "ALL".equalsIgnoreCase(actionFilter.trim())) {
            return true;
        }
        String normalized = actionFilter.trim().toUpperCase(Locale.ROOT);
        String act = item.action() != null ? item.action().toUpperCase(Locale.ROOT) : "";
        return switch (normalized) {
            case "UPLOADS", "UPLOAD" -> act.contains("UPLOAD");
            case "DELETIONS", "DELETE" -> act.contains("DELETE");
            case "COLLABORATORS", "COLLABORATOR" -> act.contains("COLLABORATOR") || act.contains("GUEST") || act.contains("ACCESS");
            case "PERMISSIONS", "SETTINGS" -> act.contains("PERMISSION") || act.contains("SETTING") || act.contains("EVENT_UPDATED");
            case "COVERS", "COVER", "EVENT_COVER", "EVENT_COVERS" ->
                    act.contains("COVER") || "EVENT_COVER".equalsIgnoreCase(item.classificationTag());
            case "GALLERY" -> "GALLERY".equalsIgnoreCase(item.category());
            case "EVENTS", "EVENT" -> "EVENTS".equalsIgnoreCase(item.category());
            case "PROFILE", "PROFILES", "PROFILE_PICTURES", "PROFILE_PICTURE", "PROFILE_AVATAR" ->
                    "PROFILE_PICTURES".equalsIgnoreCase(item.category())
                            || "PROFILE_PICTURE".equalsIgnoreCase(item.category())
                            || "PROFILE_PICTURE".equalsIgnoreCase(item.classificationTag())
                            || act.contains("PROFILE");
            default -> act.equals(normalized) || act.contains(normalized);
        };
    }

    private boolean matchesActor(ActivityLogResponse.ActivityLogItemDTO item, String actorUserId) {
        if (actorUserId == null || actorUserId.isBlank() || "ALL".equalsIgnoreCase(actorUserId.trim())) {
            return true;
        }
        return actorUserId.trim().equals(item.actorUserId());
    }

    private List<ActivityLogResponse.ActivityLogItemDTO> groupBulkMediaActivities(
            List<ActivityLogResponse.ActivityLogItemDTO> sortedItems) {
        if (sortedItems == null || sortedItems.size() <= 1) {
            return sortedItems != null ? sortedItems : List.of();
        }
        List<ActivityLogResponse.ActivityLogItemDTO> grouped = new ArrayList<>();
        int idx = 0;
        while (idx < sortedItems.size()) {
            ActivityLogResponse.ActivityLogItemDTO seed = sortedItems.get(idx);
            if (!isGroupableMediaAction(seed)) {
                grouped.add(seed);
                idx++;
                continue;
            }
            List<ActivityLogResponse.ActivityLogItemDTO> cluster = new ArrayList<>();
            cluster.add(seed);
            int nextIdx = idx + 1;
            while (nextIdx < sortedItems.size() && canMergeIntoCluster(seed, sortedItems.get(nextIdx))) {
                cluster.add(sortedItems.get(nextIdx));
                nextIdx++;
            }
            if (cluster.size() == 1) {
                grouped.add(seed);
            } else {
                grouped.add(mergeCluster(cluster));
            }
            idx = nextIdx;
        }
        return grouped;
    }

    private boolean isGroupableMediaAction(ActivityLogResponse.ActivityLogItemDTO item) {
        if (item.action() == null || item.mediaId() == null || item.mediaId().isBlank()) {
            return false;
        }
        String act = item.action().toUpperCase(Locale.ROOT);
        return "UPLOAD".equals(act) || "MEDIA_UPLOADED".equals(act)
                || "DELETE".equals(act) || "PERMANENT_DELETE".equals(act);
    }

    private boolean canMergeIntoCluster(
            ActivityLogResponse.ActivityLogItemDTO seed,
            ActivityLogResponse.ActivityLogItemDTO candidate) {
        if (!isGroupableMediaAction(candidate)) {
            return false;
        }
        if (!Objects.equals(seed.action(), candidate.action())
                || !Objects.equals(seed.category(), candidate.category())
                || !Objects.equals(seed.eventOrAlbum(), candidate.eventOrAlbum())
                || !Objects.equals(seed.actorUserId(), candidate.actorUserId())) {
            return false;
        }
        if (seed.timestamp() == null || candidate.timestamp() == null) {
            return false;
        }
        return Math.abs(Duration.between(seed.timestamp(), candidate.timestamp()).getSeconds()) <= 120L;
    }

    private ActivityLogResponse.ActivityLogItemDTO mergeCluster(List<ActivityLogResponse.ActivityLogItemDTO> cluster) {
        ActivityLogResponse.ActivityLogItemDTO first = cluster.get(0);
        long totalDelta = 0L;
        List<String> previewIds = new ArrayList<>();
        for (ActivityLogResponse.ActivityLogItemDTO item : cluster) {
            totalDelta += item.sizeDeltaBytes() != null ? item.sizeDeltaBytes() : 0L;
            if (previewIds.size() < 4 && item.mediaId() != null && !item.mediaId().isBlank()) {
                previewIds.add(item.mediaId());
            }
        }
        int count = cluster.size();
        String verb = first.action() != null && first.action().contains("DELETE")
                ? ("PERMANENT_DELETE".equalsIgnoreCase(first.action()) ? "Permanently purged" : "Deleted")
                : "Uploaded";
        String target = first.eventOrAlbum() != null ? first.eventOrAlbum() : "Gallery";
        String groupedFileName = first.fileName() != null
                ? first.fileName() + " (+" + (count - 1) + " more)"
                : count + " files";
        String details = verb + " " + count + " files in " + target;

        return ActivityLogResponse.ActivityLogItemDTO.builder()
                .id(first.id())
                .action(first.action())
                .fileName(groupedFileName)
                .mediaType(first.mediaType())
                .category(first.category())
                .classificationTag(first.classificationTag())
                .eventOrAlbum(first.eventOrAlbum())
                .role(first.role())
                .sizeDeltaBytes(totalDelta)
                .storageChangeBytes(totalDelta)
                .timestamp(first.timestamp())
                .actorUserId(first.actorUserId())
                .actorName(first.actorName())
                .actorAvatarUrl(first.actorAvatarUrl())
                .mediaId(first.mediaId())
                .mediaPreviewIds(previewIds)
                .mediaAffectedCount(count)
                .details(details)
                .build();
    }

    private boolean matchesSearch(ActivityLogResponse.ActivityLogItemDTO item, String search) {
        if (search == null || search.isBlank()) {
            return true;
        }
        String q = search.toLowerCase(Locale.ROOT).trim();
        return containsIgnoreCase(item.fileName(), q)
                || containsIgnoreCase(item.eventOrAlbum(), q)
                || containsIgnoreCase(item.actorName(), q)
                || containsIgnoreCase(item.details(), q);
    }

    private boolean containsIgnoreCase(String value, String queryLower) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(queryLower);
    }

    private String sanitizeActivityDetails(
            String actionType,
            String details,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {
        if (details == null || details.isBlank()) {
            return actionType != null ? actionType : "ACTIVITY";
        }
        if (actionType == null || !USER_IDENTITY_DETAIL_ACTIONS.contains(actionType)) {
            return details;
        }
        String withoutEmails = replaceTokens(details, EMAIL_PATTERN, email -> {
            UserIntegrationService.UserProfileDTO profile = userIntegrationService.resolveUser(null, email, requestProfiles);
            return safeDisplayName(profile != null ? profile.displayName() : null);
        });
        return replaceTokens(withoutEmails, OBJECT_ID_PATTERN, objectId -> {
            UserIntegrationService.UserProfileDTO profile = userIntegrationService.resolveUser(objectId, null, requestProfiles);
            return safeDisplayName(profile != null ? profile.displayName() : null);
        });
    }

    private String replaceTokens(String input, Pattern pattern, Function<String, String> tokenResolver) {
        Matcher matcher = pattern.matcher(input);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(result, Matcher.quoteReplacement(tokenResolver.apply(matcher.group())));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private String safeDisplayName(String candidate) {
        if (candidate == null || candidate.isBlank() || candidate.contains("@") || OBJECT_ID_PATTERN.matcher(candidate.trim()).matches()) {
            return "User";
        }
        return candidate.trim();
    }

    private static final class SummaryAccumulator {
        private int totalUploadsCount;
        private long totalUploadsBytes;
        private int totalDeletionsCount;
        private long totalDeletionsFreedBytes;
        private int galleryFilesCount;
        private long galleryFilesBytes;
        private int eventsActivitiesCount;
        private long eventsTotalBytes;
        private int profilePicturesCount;
        private long profilePicturesBytes;
        private int coverActivitiesCount;
        private long coverActivitiesBytes;

        void recordMediaEntry(MediaActivityEntryDTO entry, boolean isUpload) {
            long absSize = Math.abs(entry.sizeDeltaBytes() != null ? entry.sizeDeltaBytes() : 0L);
            if (isUpload) {
                totalUploadsCount++;
                totalUploadsBytes += absSize;
            } else {
                totalDeletionsCount++;
                totalDeletionsFreedBytes += absSize;
            }

            boolean isEventCover = entry.classificationTag() == ClassificationTag.EVENT_COVER
                    || entry.domain() == MediaDomain.EVENT_COVER;
            if (isEventCover) {
                coverActivitiesCount++;
                if (isUpload) {
                    coverActivitiesBytes += absSize;
                }
            }

            String category = entry.category() != null ? entry.category().toUpperCase(Locale.ROOT) : "GALLERY";
            switch (category) {
                case "EVENTS" -> {
                    eventsActivitiesCount++;
                    if (isUpload) eventsTotalBytes += absSize;
                }
                case "PROFILE_PICTURES", "PROFILE_PICTURE" -> {
                    profilePicturesCount++;
                    if (isUpload) profilePicturesBytes += absSize;
                }
                default -> {
                    galleryFilesCount++;
                    if (isUpload) galleryFilesBytes += absSize;
                }
            }
        }

        void recordEventActivity(boolean isCoverActivity, Long signedDeltaBytes) {
            eventsActivitiesCount++;
            if (isCoverActivity) {
                coverActivitiesCount++;
                if (signedDeltaBytes != null && signedDeltaBytes > 0) {
                    coverActivitiesBytes += signedDeltaBytes;
                }
            }
        }

        ActivityLogResponse.ActivityLogSummaryDTO build() {
            return ActivityLogResponse.ActivityLogSummaryDTO.builder()
                    .totalUploadsCount(totalUploadsCount)
                    .totalUploadsBytes(totalUploadsBytes)
                    .totalDeletionsCount(totalDeletionsCount)
                    .totalDeletionsFreedBytes(totalDeletionsFreedBytes)
                    .storageChangeBytes(totalUploadsBytes - totalDeletionsFreedBytes)
                    .totalActionsCount(totalUploadsCount + totalDeletionsCount + eventsActivitiesCount)
                    .galleryFilesCount(galleryFilesCount)
                    .galleryFilesBytes(galleryFilesBytes)
                    .eventsActivitiesCount(eventsActivitiesCount)
                    .eventsTotalBytes(eventsTotalBytes)
                    .profilePicturesCount(profilePicturesCount)
                    .profilePicturesBytes(profilePicturesBytes)
                    .coverActivitiesCount(coverActivitiesCount)
                    .coverActivitiesBytes(coverActivitiesBytes)
                    .build();
        }
    }
}
