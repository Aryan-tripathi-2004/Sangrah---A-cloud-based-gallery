package com.example.Auth.infrastructure.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "gallery-purge-auth", url = "${gallery.service.url}")
public interface GalleryPurgeClient {

    @DeleteMapping("/internal/api/v1/gallery/user/{userId}")
    void deleteUserGallery(@PathVariable("userId") String userId);
}
