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

/** 总管理员接口：审批新单位申请、管理单位与单位管理员。 */
@RestController
@RequestMapping("/app/admin")
public class UnitGovernanceAdminController {

    private final GovernanceService governanceService;

    public UnitGovernanceAdminController(GovernanceService governanceService) {
        this.governanceService = governanceService;
    }

    @GetMapping("/unit-applications")
    public AppResult<PageResult<GovernanceDtos.GovernanceApplicationItem>> unitApplications(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return governanceService.listNewUnitApplications(credential, status, page, size);
    }

    @PostMapping("/unit-applications/{applicationId}/review")
    public AppResult<GovernanceDtos.GovernanceReviewResponse> review(
            @RequestHeader("Authorization") String credential,
            @PathVariable String applicationId,
            @RequestBody GovernanceDtos.ReviewUnitApplicationRequest request) {
        return governanceService.reviewNewUnitApplication(credential, applicationId, request);
    }

    @GetMapping("/units")
    public AppResult<PageResult<GovernanceDtos.UnitView>> units(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return governanceService.listUnits(credential, keyword, status, page, size);
    }

    @PostMapping("/units/{unitId}/status")
    public AppResult<Void> updateUnitStatus(
            @RequestHeader("Authorization") String credential,
            @PathVariable String unitId,
            @RequestBody GovernanceDtos.UnitStatusRequest request) {
        return governanceService.updateUnitStatus(credential, unitId, request == null ? null : request.status());
    }

    @PostMapping("/units/{unitId}/admin")
    public AppResult<Void> transferUnitAdmin(
            @RequestHeader("Authorization") String credential,
            @PathVariable String unitId,
            @RequestBody GovernanceDtos.TransferUnitAdminRequest request) {
        return governanceService.transferUnitAdmin(credential, unitId, request);
    }
}
