package com.example.Media.application.service.interfaces;

import com.example.Media.infrastructure.persistence.document.MediaDocument;
import org.springframework.http.ResponseEntity;

/**
 * Contract for resolving media metadata vs binary / HTTP byte-range streams.
 */
public interface IMediaContentResolver {

    ResponseEntity<?> buildMediaResponse(
            MediaDocument mediaDoc,
            String acceptHeader,
            String rangeHeader,
            Boolean raw);

    boolean shouldStreamBinary(String acceptHeader);
}
