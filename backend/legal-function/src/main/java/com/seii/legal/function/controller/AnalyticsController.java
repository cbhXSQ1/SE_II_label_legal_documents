package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotatorFeedbackView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.AnnotationAnalyticsView;
import com.seii.legal.function.dto.analytics.AnalyticsViews.TeachingAnalyticsView;
import com.seii.legal.function.service.AnalyticsAppService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/analytics")
public class AnalyticsController {

    private final AnalyticsAppService analyticsAppService;

    public AnalyticsController(AnalyticsAppService analyticsAppService) {
        this.analyticsAppService = analyticsAppService;
    }

    @GetMapping("/teaching")
    public AppResult<TeachingAnalyticsView> teaching(
            @RequestHeader("Authorization") String credential,
            @RequestParam(value = "classId", required = false) String classId,
            @RequestParam(value = "studentId", required = false) String studentId,
            @RequestParam(value = "exerciseId", required = false) String exerciseId) {
        return analyticsAppService.teaching(credential, classId, studentId, exerciseId);
    }

    @GetMapping("/annotation")
    public AppResult<AnnotationAnalyticsView> annotation(
            @RequestHeader("Authorization") String credential,
            @RequestParam(value = "taskId", required = false) String taskId) {
        return analyticsAppService.annotation(credential, taskId);
    }

    @GetMapping("/annotation/me")
    public AppResult<AnnotatorFeedbackView> annotationMe(
            @RequestHeader("Authorization") String credential) {
        return analyticsAppService.annotationMe(credential);
    }
}
