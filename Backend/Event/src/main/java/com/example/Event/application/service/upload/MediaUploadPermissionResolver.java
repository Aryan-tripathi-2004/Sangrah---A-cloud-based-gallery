package com.example.Event.application.service.upload;

import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.exception.ForbiddenOperationException;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

/**
 * Ordered Chain-of-Responsibility resolver that selects the first matching
 * {@link MediaUploadPermissionStrategy} to determine upload authorization and initial approval status.
 */
@Component
public class MediaUploadPermissionResolver {

    private final List<MediaUploadPermissionStrategy> strategies;

    public MediaUploadPermissionResolver(List<MediaUploadPermissionStrategy> strategies) {
        this.strategies = strategies.stream()
                .sorted(Comparator.comparingInt(MediaUploadPermissionStrategy::order))
                .toList();
    }

    /**
     * Evaluates ordered strategies and fails closed when no strategy supports the given context.
     */
    public ApprovalStatus resolve(UploadContext context) {
        return strategies.stream()
                .filter(strategy -> strategy.supports(context))
                .findFirst()
                .map(strategy -> strategy.resolveStatus(context))
                .orElseThrow(() -> new ForbiddenOperationException("Upload forbidden."));
    }
}
