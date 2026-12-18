package com.seii.legal.function.controller;

import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.BatchResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.CreateAnnotationAiBatchCommand;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.EventResult;
import com.seii.legal.function.dto.ai.AiAnnotationTrackingDtos.RecordAnnotationAiEventCommand;
import com.seii.legal.function.service.AnnotationAiTrackingService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 标注建议追踪埋点接口；与现有 /app/ai 控制器共享前缀但路由不冲突。
 */
@RestController
@RequestMapping("/app/ai")
public class AnnotationAiTrackingController {

    private final AnnotationAiTrackingService trackingService;

    public AnnotationAiTrackingController(AnnotationAiTrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @PostMapping("/annotation-batches")
    public AppResult<BatchResult> createBatch(
            @RequestHeader("Authorization") String credential,
            @RequestBody(required = false) CreateAnnotationAiBatchCommand command) {
        return trackingService.createBatch(credential, command);
    }

    @PostMapping("/annotation-events")
    public AppResult<EventResult> recordEvent(
            @RequestHeader("Authorization") String credential,
            @RequestBody(required = false) RecordAnnotationAiEventCommand command) {
        return trackingService.recordEvent(credential, command);
    }
}
