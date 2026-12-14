package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.profile.ChangePasswordCommand;
import com.seii.legal.function.dto.profile.ProfileView;
import com.seii.legal.function.dto.profile.UpdateProfileCommand;
import com.seii.legal.function.service.ProfileAppService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/profile")
public class ProfileController {

    private final ProfileAppService profileAppService;

    public ProfileController(ProfileAppService profileAppService) {
        this.profileAppService = profileAppService;
    }

    @GetMapping
    public AppResult<ProfileView> profile(@RequestHeader("Authorization") String credential) {
        return profileAppService.profile(credential);
    }

    @PutMapping
    public AppResult<ProfileView> update(
            @RequestHeader("Authorization") String credential,
            @RequestBody UpdateProfileCommand command) {
        return profileAppService.update(credential, command);
    }

    @PostMapping("/password")
    public AppResult<Void> changePassword(
            @RequestHeader("Authorization") String credential,
            @RequestBody ChangePasswordCommand command) {
        return profileAppService.changePassword(credential, command);
    }
}
