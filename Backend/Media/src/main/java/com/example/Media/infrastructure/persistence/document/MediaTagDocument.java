package com.example.Media.infrastructure.persistence.document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * MongoDB document representing a custom user-defined tag (e.g. "Trip", "Nature").
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "media_tags")
@CompoundIndex(name = "user_tag_unique_idx", def = "{'userId': 1, 'name': 1}", unique = true)
public class MediaTagDocument {

    @Id
    private String id;

    @Indexed
    private String userId;

    @Indexed
    private String name;

    private String color;

    private Instant createdAt;

    @Version
    private Long version;
}
