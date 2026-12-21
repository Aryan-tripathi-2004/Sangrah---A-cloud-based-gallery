package com.example.Media.api.dto.request;

import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploaderRole;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChunkUploadInitRequest {

    @NotBlank(message = "User ID is required")
    private String userId;

    @NotNull(message = "Media domain is required")
    private MediaDomain domain;

    private String entityRefId;
    private String entityName;
    private ClassificationTag classificationTag;

    @NotBlank(message = "Original file name is required")
    private String originalFileName;

    private String declaredMimeType;

    @Min(value = 1, message = "File size must be greater than 0 bytes")
    private long declaredSizeBytes;

    private String uploaderUserId;
    private String uploaderName;
    private UploaderRole uploaderRole;
    private List<String> customTags;
    private String batchId;
}
