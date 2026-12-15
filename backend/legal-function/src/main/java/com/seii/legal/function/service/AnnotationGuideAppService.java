package com.seii.legal.function.service;

import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.ReadingRecord;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.annotation.ConfirmGuideCommand;
import com.seii.legal.function.dto.annotation.TaskGuideView;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.GuideVersionRegistry;
import com.seii.legal.function.support.TimeFormats;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnnotationGuideAppService {

    private static final String TASK_REFERENCE = "TASK";
    private static final Set<IdentityType> READ_ROLES = Set.of(
            IdentityType.ANNOTATOR, IdentityType.ARBITER, IdentityType.EXPERT,
            IdentityType.TASK_MANAGER, IdentityType.ADMIN);
    private static final Set<IdentityType> ANNOTATOR_ONLY = Set.of(IdentityType.ANNOTATOR);

    private final AuthActionTemplate authTemplate;
    private final TaskRepository taskRepository;
    private final GuideRepository guideRepository;
    private final GuideVersionRegistry guideVersionRegistry;

    public AnnotationGuideAppService(
            AuthActionTemplate authTemplate,
            TaskRepository taskRepository,
            GuideRepository guideRepository,
            GuideVersionRegistry guideVersionRegistry) {
        this.authTemplate = authTemplate;
        this.taskRepository = taskRepository;
        this.guideRepository = guideRepository;
        this.guideVersionRegistry = guideVersionRegistry;
    }

    @Transactional(readOnly = true)
    public AppResult<TaskGuideView> taskGuide(String credential, String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return AppResult.fail("任务不存在");
        }
        return authTemplate.execute(credential, READ_ROLES, taskId, null,
                "无权查看任务绑定指南", ctx -> {
                    AnnotationTask task = taskRepository.findById(taskId).orElse(null);
                    if (task == null) {
                        return AppResult.fail("任务不存在");
                    }
                    String version = guideRepository.findReference(TASK_REFERENCE, taskId)
                            .orElse(task.guideVersion());
                    GuideVersion guide = guideVersionRegistry.find(version).orElse(null);
                    boolean confirmed = guideRepository
                            .findReadingRecord(ctx.user().accountId(), version)
                            .map(ReadingRecord::confirmed)
                            .orElse(false);
                    String scope = guide == null ? "全部任务" : guide.scope();
                    List<com.seii.legal.data.entity.GuideTypeItem> nonProps = guide == null
                            ? List.of() : safeList(guide.nonPropositionTypes());
                    List<com.seii.legal.data.entity.GuideTypeItem> props = guide == null
                            ? List.of() : safeList(guide.propositionTypes());
                    List<com.seii.legal.data.entity.GuideRelationItem> relations = guide == null
                            ? List.of() : safeList(guide.relationTypes());
                    return AppResult.ok(new TaskGuideView(version, scope, confirmed,
                            nonProps, props, relations,
                            guide == null ? null : guide.diagramRules()));
                });
    }

    @Transactional
    public AppResult<Void> confirmGuide(String credential, ConfirmGuideCommand command) {
        if (command == null || command.taskId() == null || command.taskId().isBlank()) {
            return AppResult.fail("任务不存在");
        }
        return authTemplate.execute(credential, ANNOTATOR_ONLY, command.taskId(), null,
                "仅标注员需确认指南阅读", ctx -> {
                    AnnotationTask task = taskRepository.findById(command.taskId()).orElse(null);
                    if (task == null) {
                        return AppResult.fail("任务不存在");
                    }
                    if (task.annotatorIds() == null
                            || !task.annotatorIds().contains(ctx.user().accountId())) {
                        return AppResult.fail("只有本任务标注员可以标注");
                    }
                    String version = guideRepository.findReference(TASK_REFERENCE, command.taskId())
                            .orElse(task.guideVersion());
                    if (version == null || version.isBlank()) {
                        return AppResult.fail("任务未绑定指南版本，请联系管理员补充或调整任务绑定版本");
                    }
                    try {
                        guideVersionRegistry.resolve(version);
                    } catch (BusinessException exception) {
                        return AppResult.fail(exception.getMessage()
                                + "，请联系管理员补充或调整任务绑定版本");
                    }
                    LocalDateTime now = TimeFormats.now();
                    guideRepository.saveReadingRecord(new ReadingRecord(
                            ctx.user().accountId(), version, now,
                            command.confirmed() ? now : null, command.confirmed()));
                    return AppResult.ok(null, List.of("进入标注工作台"));
                });
    }

    private static <T> List<T> safeList(List<T> input) {
        return input == null ? List.of() : input;
    }
}
