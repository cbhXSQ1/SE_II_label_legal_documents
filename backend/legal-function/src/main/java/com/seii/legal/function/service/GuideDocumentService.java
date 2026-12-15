package com.seii.legal.function.service;

import com.seii.legal.common.doc.GuideDocumentRenderer;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.GuideDocument;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.StoredFile;
import com.seii.legal.data.repository.FileRepository;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.function.dto.publicquery.GuideDocumentView;
import com.seii.legal.function.dto.publicquery.GuideThumbnailView;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.GuideVersionRegistry;
import com.seii.legal.function.support.TimeFormats;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 指南完整文档预览：所有已登录身份可读；首次访问旧版本时从原件生成 HTML 并缓存到 guide_document。
 */
@Service
public class GuideDocumentService {

    private final AuthActionTemplate authTemplate;
    private final GuideVersionRegistry guideVersionRegistry;
    private final GuideRepository guideRepository;
    private final FileRepository fileRepository;

    public GuideDocumentService(
            AuthActionTemplate authTemplate,
            GuideVersionRegistry guideVersionRegistry,
            GuideRepository guideRepository,
            FileRepository fileRepository) {
        this.authTemplate = authTemplate;
        this.guideVersionRegistry = guideVersionRegistry;
        this.guideRepository = guideRepository;
        this.fileRepository = fileRepository;
    }

    @Transactional
    public AppResult<GuideDocumentView> preview(String credential, String version) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            GuideVersion guide = version == null || version.isBlank()
                    ? null : guideVersionRegistry.find(version.trim()).orElse(null);
            if (guide == null) {
                return AppResult.fail("指南版本不存在");
            }
            GuideDocument document = resolveDocument(guide);
            return AppResult.ok(view(guide, document));
        });
    }

    @Transactional
    public AppResult<GuideThumbnailView> thumbnail(String credential, String version) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            GuideVersion guide = version == null || version.isBlank()
                    ? null : guideVersionRegistry.find(version.trim()).orElse(null);
            if (guide == null) {
                return AppResult.fail("指南版本不存在");
            }
            GuideDocument document = resolveDocument(guide);
            String html = document.htmlContent();
            String excerpt = html == null || html.isBlank()
                    ? null : GuideDocumentRenderer.excerptHtml(html, 900);
            return AppResult.ok(new GuideThumbnailView(
                    guide.version(),
                    document.fileName(),
                    document.format(),
                    excerpt,
                    guide.fileId() != null && !guide.fileId().isBlank(),
                    html != null && !html.isBlank()));
        });
    }

    private GuideDocument resolveDocument(GuideVersion guide) {
        String key = guide.version();
        GuideDocument cached = guideRepository.findDocument(key).orElse(null);
        if (cached != null && cached.htmlContent() != null && !cached.htmlContent().isBlank()) {
            return cached;
        }
        if (cached != null && (cached.format() != null || cached.fileName() != null)) {
            return cached;
        }
        boolean hasFile = guide.fileId() != null && !guide.fileId().isBlank();
        if (!hasFile) {
            return new GuideDocument(key,
                    cached == null ? null : cached.fileName(),
                    cached == null ? null : cached.format(),
                    null,
                    cached == null ? null : cached.updatedAt());
        }
        StoredFile file = fileRepository.find(guide.fileId()).orElse(null);
        if (file == null || file.content() == null || file.content().length == 0) {
            return new GuideDocument(key,
                    cached == null ? null : cached.fileName(),
                    cached == null ? null : cached.format(),
                    null,
                    cached == null ? null : cached.updatedAt());
        }
        String format = GuideDocumentRenderer.normalizeFormat(file.format(), file.fileName());
        String html = GuideDocumentRenderer.renderHtml(file.content(), format, file.fileName());
        LocalDateTime now = TimeFormats.now();
        GuideDocument document = new GuideDocument(key, file.fileName(), format, html, now);
        guideRepository.saveDocument(document);
        return document;
    }

    @Transactional(readOnly = true)
    public AppResult<StoredFile> originalFile(String credential, String version) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            GuideVersion guide = version == null || version.isBlank()
                    ? null : guideVersionRegistry.find(version.trim()).orElse(null);
            if (guide == null) {
                return AppResult.fail("指南版本不存在");
            }
            if (guide.fileId() == null || guide.fileId().isBlank()) {
                return AppResult.fail("该指南没有保存原始文档");
            }
            StoredFile file = fileRepository.find(guide.fileId()).orElse(null);
            if (file == null || file.content() == null) {
                return AppResult.fail("指南原始文档不存在");
            }
            return AppResult.ok(file);
        });
    }

    private static GuideDocumentView view(GuideVersion guide, GuideDocument document) {
        boolean hasFile = guide.fileId() != null && !guide.fileId().isBlank();
        return new GuideDocumentView(
                guide.version(),
                document.fileName(),
                document.format(),
                document.htmlContent(),
                hasFile);
    }
}
