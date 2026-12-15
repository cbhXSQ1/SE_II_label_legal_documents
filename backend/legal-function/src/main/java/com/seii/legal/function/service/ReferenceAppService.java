package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.GuideFaqDocument;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.GuideFaqRepository;
import com.seii.legal.function.dto.reference.GuideFaqView;
import com.seii.legal.function.dto.reference.SaveGuideFaqCommand;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.GuideVersionRegistry;
import com.seii.legal.function.support.TimeFormats;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 公共资料：疑难问题文档。任何已登录身份可读，管理员可维护。
 */
@Service
public class ReferenceAppService {

    private static final Set<IdentityType> ADMIN_ONLY = Set.of(IdentityType.ADMIN);
    private static final Set<String> STATUSES = Set.of(
            GuideFaqDocument.STATUS_DRAFT, GuideFaqDocument.STATUS_PUBLISHED);

    private final AuthActionTemplate authTemplate;
    private final GuideFaqRepository faqRepository;
    private final AccountRepository accountRepository;
    private final GuideVersionRegistry guideVersionRegistry;

    public ReferenceAppService(
            AuthActionTemplate authTemplate,
            GuideFaqRepository faqRepository,
            AccountRepository accountRepository,
            GuideVersionRegistry guideVersionRegistry) {
        this.authTemplate = authTemplate;
        this.faqRepository = faqRepository;
        this.accountRepository = accountRepository;
        this.guideVersionRegistry = guideVersionRegistry;
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<GuideFaqView>> listFaqs(
            String credential, String keyword, String guideVersion, Integer page, Integer size) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            boolean includeDrafts = ctx.user().identity() == IdentityType.ADMIN;
            PageResult<GuideFaqDocument> docs = faqRepository.search(
                    normalizeKeyword(keyword),
                    normalizeVersion(guideVersion),
                    includeDrafts,
                    PageResult.normalizePage(page),
                    PageResult.normalizeSize(size));
            return AppResult.ok(new PageResult<>(
                    toViews(docs.records()), docs.total(), docs.page(), docs.size()));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<GuideFaqView> faqDetail(String credential, String faqId) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            GuideFaqDocument doc = faqId == null || faqId.isBlank()
                    ? null : faqRepository.findById(faqId.trim()).orElse(null);
            if (doc == null || (!GuideFaqDocument.STATUS_PUBLISHED.equals(doc.status())
                    && ctx.user().identity() != IdentityType.ADMIN)) {
                return AppResult.fail("文档不存在或未发布");
            }
            return AppResult.ok(toViews(List.of(doc)).get(0));
        });
    }

    @Transactional
    public AppResult<GuideFaqView> createFaq(String credential, SaveGuideFaqCommand command) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null,
                "仅管理员可维护疑难问题文档", ctx -> {
                    String error = validate(command);
                    if (error != null) {
                        return AppResult.fail(error);
                    }
                    LocalDateTime now = TimeFormats.now();
                    String authorId = ctx.user().accountId();
                    GuideFaqDocument document = new GuideFaqDocument(
                            null,
                            command.title().trim(),
                            normalizeVersion(command.guideVersion()),
                            command.problem().trim(),
                            command.resolution().trim(),
                            normalizeTags(command.tags()),
                            normalizeStatus(command.status()),
                            authorId,
                            authorId,
                            now,
                            now);
                    String id = faqRepository.save(document);
                    GuideFaqDocument saved = faqRepository.findById(id).orElse(document);
                    return AppResult.ok(toViews(List.of(saved)).get(0));
                });
    }

    @Transactional
    public AppResult<GuideFaqView> updateFaq(
            String credential, String faqId, SaveGuideFaqCommand command) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null,
                "仅管理员可维护疑难问题文档", ctx -> {
                    GuideFaqDocument existing = faqId == null || faqId.isBlank()
                            ? null : faqRepository.findById(faqId.trim()).orElse(null);
                    if (existing == null) {
                        return AppResult.fail("文档不存在或已被删除");
                    }
                    String error = validate(command);
                    if (error != null) {
                        return AppResult.fail(error);
                    }
                    LocalDateTime now = TimeFormats.now();
                    GuideFaqDocument updated = new GuideFaqDocument(
                            existing.faqId(),
                            command.title().trim(),
                            normalizeVersion(command.guideVersion()),
                            command.problem().trim(),
                            command.resolution().trim(),
                            normalizeTags(command.tags()),
                            normalizeStatus(command.status()),
                            existing.authorId(),
                            ctx.user().accountId(),
                            existing.createdAt(),
                            now);
                    faqRepository.update(updated);
                    return AppResult.ok(toViews(List.of(updated)).get(0));
                });
    }

    @Transactional
    public AppResult<Void> deleteFaq(String credential, String faqId) {
        return authTemplate.execute(credential, ADMIN_ONLY, null, null,
                "仅管理员可维护疑难问题文档", ctx -> {
                    if (faqId == null || faqId.isBlank() || !faqRepository.delete(faqId.trim())) {
                        return AppResult.fail("文档不存在或已被删除");
                    }
                    return AppResult.ok(null);
                });
    }

    private String validate(SaveGuideFaqCommand command) {
        if (command == null) {
            return "请填写文档内容";
        }
        String title = command.title() == null ? "" : command.title().trim();
        if (title.isEmpty()) {
            return "请填写文档标题";
        }
        if (title.length() > 255) {
            return "文档标题不能超过 255 个字符";
        }
        if (command.problem() == null || command.problem().trim().isEmpty()) {
            return "请填写遇到的问题或分歧";
        }
        if (command.resolution() == null || command.resolution().trim().isEmpty()) {
            return "请填写处理办法或结论";
        }
        String status = normalizeStatus(command.status());
        if (!STATUSES.contains(status)) {
            return "文档状态只能是草稿或已发布";
        }
        String version = normalizeVersion(command.guideVersion());
        if (version != null && guideVersionRegistry.find(version).isEmpty()) {
            return "关联的指南版本不存在";
        }
        return null;
    }

    private List<GuideFaqView> toViews(List<GuideFaqDocument> docs) {
        if (docs == null || docs.isEmpty()) {
            return List.of();
        }
        Set<String> accountIds = new LinkedHashSet<>();
        for (GuideFaqDocument doc : docs) {
            if (doc.authorId() != null && !doc.authorId().isBlank()) {
                accountIds.add(doc.authorId());
            }
            if (doc.updatedBy() != null && !doc.updatedBy().isBlank()) {
                accountIds.add(doc.updatedBy());
            }
        }
        Map<String, Account> accounts = accountRepository.findByIds(accountIds);
        return docs.stream().map(doc -> new GuideFaqView(
                doc.faqId(),
                doc.title(),
                doc.guideVersion(),
                doc.problem(),
                doc.resolution(),
                doc.tags() == null ? List.of() : doc.tags(),
                doc.status(),
                nameOf(accounts, doc.authorId()),
                nameOf(accounts, doc.updatedBy()),
                doc.createdAt(),
                doc.updatedAt())).toList();
    }

    private static String nameOf(Map<String, Account> accounts, String accountId) {
        Account account = accountId == null ? null : accounts.get(accountId);
        return account == null ? null : account.name();
    }

    private static String normalizeKeyword(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizeVersion(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizeStatus(String value) {
        if (value == null || value.isBlank()) {
            return GuideFaqDocument.STATUS_PUBLISHED;
        }
        return value.trim().toUpperCase();
    }

    private static List<String> normalizeTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        return tags.stream()
                .filter(item -> item != null && !item.isBlank())
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .distinct()
                .limit(20)
                .toList();
    }
}
