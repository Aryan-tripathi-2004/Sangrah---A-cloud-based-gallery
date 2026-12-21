package com.example.Notification.infrastructure.persistence.document;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import com.example.Notification.shared.enums.NotificationCategory;
import com.example.Notification.shared.enums.NotificationType;

import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("notifications")
@CompoundIndex(name = "recipientUserId_read_idx", def = "{'recipientUserId': 1, 'read': 1}")
@CompoundIndex(name = "recipientUserId_createdAt_idx", def = "{'recipientUserId': 1, 'createdAt': -1}")
@CompoundIndex(name = "recipientUserId_category_createdAt_idx", def = "{'recipientUserId': 1, 'category': 1, 'createdAt': -1}")
public class NotificationDocument {
    @Id
    private String id;

    @Version
    private Long version;

    @Indexed
    private String recipientUserId;

    private NotificationType type;

    private NotificationCategory category;

    private NotificationPayload payload;

    private boolean read;

    private Instant readAt;

    @Indexed(name = "createdAt_idx")
    private Instant createdAt;
}
