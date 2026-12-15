package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.ai.AiDtos.PreferenceView;
import com.seii.legal.function.dto.ai.AiDtos.ProviderListView;
import com.seii.legal.function.dto.ai.AiDtos.ProviderTestCommand;
import com.seii.legal.function.dto.ai.AiDtos.ProviderView;
import com.seii.legal.function.dto.ai.AiDtos.SavePreferenceCommand;
import com.seii.legal.function.dto.ai.AiDtos.SaveProviderCommand;
import com.seii.legal.function.dto.ai.AiDtos.TestProviderResponse;
import com.seii.legal.function.service.AiProviderAppService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/ai")
public class AiProviderController {
    private final AiProviderAppService providerService;

    public AiProviderController(AiProviderAppService providerService) {
        this.providerService = providerService;
    }

    @GetMapping("/providers")
    public AppResult<ProviderListView> list(@RequestHeader("Authorization") String credential) {
        return providerService.list(credential);
    }

    @PostMapping("/providers/save")
    public AppResult<ProviderView> save(
            @RequestHeader("Authorization") String credential,
            @RequestBody SaveProviderCommand command) {
        return providerService.save(credential, command);
    }

    @DeleteMapping("/providers/{providerId}")
    public AppResult<Void> delete(
            @RequestHeader("Authorization") String credential,
            @PathVariable String providerId) {
        return providerService.delete(credential, providerId);
    }

    @PostMapping("/providers/test")
    public AppResult<TestProviderResponse> test(
            @RequestHeader("Authorization") String credential,
            @RequestBody ProviderTestCommand command) {
        return providerService.test(credential, command == null ? null : command.providerId());
    }

    @PostMapping("/preference")
    public AppResult<PreferenceView> savePreference(
            @RequestHeader("Authorization") String credential,
            @RequestBody SavePreferenceCommand command) {
        return providerService.savePreference(credential, command);
    }
}
