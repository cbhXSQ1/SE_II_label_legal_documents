package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.ApplyCommand;
import com.seii.legal.function.dto.ApplyResult;
import com.seii.legal.function.dto.ApplicationStatusView;
import com.seii.legal.function.dto.LoginCommand;
import com.seii.legal.function.dto.OptionsView;
import com.seii.legal.function.dto.SelectCommand;
import com.seii.legal.function.dto.SessionView;
import com.seii.legal.function.service.AuthAppService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/auth")
public class AuthController {

    private final AuthAppService authAppService;
    private final com.seii.legal.function.service.GovernanceService governanceService;

    public AuthController(AuthAppService authAppService,
                          com.seii.legal.function.service.GovernanceService governanceService) {
        this.authAppService = authAppService;
        this.governanceService = governanceService;
    }

    @PostMapping("/login")
    public AppResult<SessionView> login(@RequestBody LoginCommand command) {
        return authAppService.login(command);
    }

    @PostMapping("/select")
    public AppResult<SessionView> select(
            @RequestHeader("Authorization") String credential,
            @RequestBody SelectCommand command) {
        return authAppService.select(credential, command);
    }

    @PostMapping("/logout")
    public AppResult<Void> logout(@RequestHeader("Authorization") String credential) {
        return authAppService.logout(credential);
    }

    @PostMapping("/apply")
    public AppResult<ApplyResult> apply(@RequestBody ApplyCommand command) {
        return authAppService.apply(command);
    }

    @GetMapping("/application")
    public AppResult<ApplicationStatusView> application(
            @RequestParam(value = "applicationId", required = false) String applicationId,
            @RequestParam(value = "account", required = false) String account,
            @RequestParam(value = "name", required = false) String name) {
        return authAppService.applicationStatus(applicationId, account, name);
    }

    @GetMapping("/units")
    public AppResult<java.util.List<com.seii.legal.function.dto.GovernanceDtos.PublicUnit>> units() {
        return governanceService.publicUnits();
    }

    @GetMapping("/options")
    public AppResult<OptionsView> options(@RequestHeader("Authorization") String credential) {
        return authAppService.options(credential);
    }
}
