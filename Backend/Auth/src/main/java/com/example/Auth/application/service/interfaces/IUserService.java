package com.example.Auth.application.service.interfaces;

import com.example.Auth.api.dto.UserDTO;
import com.example.Auth.api.dto.request.ChangePasswordRequest;
import com.example.Auth.api.dto.request.UpdateProfileRequest;
import com.example.Auth.api.dto.response.PublicProfileResponse;
import com.example.Auth.api.dto.response.UserWrapperResponse;
import com.example.Auth.api.dto.response.UsernameAvailabilityResponse;
import org.springframework.web.multipart.MultipartFile;

import java.util.Collection;
import java.util.Map;

public interface IUserService {
    UserDTO getUserById(String userId);
    UserDTO getUserByEmail(String email);
    PublicProfileResponse getPublicProfileByUsername(String username);
    PublicProfileResponse getPublicProfileByUsername(String username, String viewerUserId);
    Map<String, UserDTO> getUsersByIds(Collection<String> userIds);
    UsernameAvailabilityResponse checkUsernameAvailability(String username);
    UserWrapperResponse getUserWrapperById(String userId);
    UserWrapperResponse getUserWrapperByEmail(String email);
    UserWrapperResponse findUserWrapper(String id, String email);
    UserDTO updateUser(String userId, UpdateProfileRequest updateRequest);
    void changePassword(String userId, ChangePasswordRequest request);
    UserDTO uploadProfilePicture(String userId, MultipartFile file);
    void deleteUser(String userId);
    void deleteUser(String userId, boolean immediate);
}
