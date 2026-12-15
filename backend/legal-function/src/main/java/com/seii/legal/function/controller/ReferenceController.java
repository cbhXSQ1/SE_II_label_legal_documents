package com.seii.legal.function.controller;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.function.dto.reference.GuideFaqView;
import com.seii.legal.function.dto.reference.SaveGuideFaqCommand;
import com.seii.legal.function.service.ReferenceAppService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/reference")
public class ReferenceController {

    private final ReferenceAppService referenceAppService;

    public ReferenceController(ReferenceAppService referenceAppService) {
        this.referenceAppService = referenceAppService;
    }

    @GetMapping("/faqs")
    public AppResult<PageResult<GuideFaqView>> listFaqs(
            @RequestHeader("Authorization") String credential,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String guideVersion,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return referenceAppService.listFaqs(credential, keyword, guideVersion, page, size);
    }

    @GetMapping("/faqs/{faqId}")
    public AppResult<GuideFaqView> faqDetail(
            @RequestHeader("Authorization") String credential,
            @PathVariable String faqId) {
        return referenceAppService.faqDetail(credential, faqId);
    }

    @PostMapping("/admin/faqs")
    public AppResult<GuideFaqView> createFaq(
            @RequestHeader("Authorization") String credential,
            @RequestBody SaveGuideFaqCommand command) {
        return referenceAppService.createFaq(credential, command);
    }

    @PutMapping("/admin/faqs/{faqId}")
    public AppResult<GuideFaqView> updateFaq(
            @RequestHeader("Authorization") String credential,
            @PathVariable String faqId,
            @RequestBody SaveGuideFaqCommand command) {
        return referenceAppService.updateFaq(credential, faqId, command);
    }

    @DeleteMapping("/admin/faqs/{faqId}")
    public AppResult<Void> deleteFaq(
            @RequestHeader("Authorization") String credential,
            @PathVariable String faqId) {
        return referenceAppService.deleteFaq(credential, faqId);
    }
}
