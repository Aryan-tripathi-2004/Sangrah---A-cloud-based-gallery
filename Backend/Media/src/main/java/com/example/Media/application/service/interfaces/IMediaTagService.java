package com.example.Media.application.service.interfaces;

import com.example.Media.api.dto.request.CreateTagRequest;
import com.example.Media.api.dto.request.UpdateMediaTagsRequest;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.api.dto.response.MediaTagResponse;

import java.util.List;

public interface IMediaTagService {
    List<MediaTagResponse> listUserTags(String userId);
    MediaTagResponse createTag(String userId, CreateTagRequest request);
    void deleteTag(String userId, String tagName);
    MediaResponse assignTagsToMedia(String mediaId, String userId, UpdateMediaTagsRequest request);
    MediaResponse removeTagFromMedia(String mediaId, String userId, String tagName);
}
