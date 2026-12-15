package com.seii.legal.function.controller;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.GovernanceDtos;
import com.seii.legal.function.service.GovernanceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 单位管理员接口：审批本单位已有单位申请、查看本单位成员。 */
@RestController
@RequestMapping("/app/unit-admin")
public class UnitAdminController {

    private final GovernanceService governanceService;

    public UnitAdminController(GovernanceService governanceService) {
        this.governanceService = governanceService;
    }

    @GetMapping("/applications")
    public AppResult<PageResult<GovernanceDtos.GovernanceApplicationItem>> applications(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return governanceService.listUnitApplications(credential, status, page, size);
    }

    @PostMapping("/applications/{applicationId}/review")
    public AppResult<GovernanceDtos.GovernanceReviewResponse> review(
            @RequestHeader("Authorization") String credential,
            @PathVariable String applicationId,
            @RequestBody GovernanceDtos.ReviewUnitApplicationRequest request) {
        return governanceService.reviewUnitApplication(credential, applicationId, request);
    }

    @GetMapping("/members")
    public AppResult<PageResult<GovernanceDtos.UnitMemberView>> members(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return governanceService.listUnitMembers(credential, keyword, page, size);
    }
}
