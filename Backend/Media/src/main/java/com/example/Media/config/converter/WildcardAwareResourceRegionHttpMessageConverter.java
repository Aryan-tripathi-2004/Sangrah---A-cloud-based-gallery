package com.example.Media.config.converter;

import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ResourceRegionHttpMessageConverter;
import org.springframework.lang.Nullable;

import java.lang.reflect.Type;

/**
 * Extends {@link ResourceRegionHttpMessageConverter} so controller methods returning
 * wildcard {@code ResponseEntity<?>} with a {@link ResourceRegion} body match this converter
 * instead of failing with {@code HttpMessageNotWritableException} when a media Content-Type
 * such as {@code video/mp4} is preset.
 */
public class WildcardAwareResourceRegionHttpMessageConverter extends ResourceRegionHttpMessageConverter {

    @Override
    public boolean canWrite(@Nullable Type type, @Nullable Class<?> clazz, @Nullable MediaType mediaType) {
        if (super.canWrite(type, clazz, mediaType)) {
            return true;
        }
        return clazz != null && ResourceRegion.class.isAssignableFrom(clazz) && canWrite(mediaType);
    }
}
