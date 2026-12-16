package com.seii.legal.function.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.doc.GuideDocumentRenderer;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.AiModels.AiConversation;
import com.seii.legal.data.entity.AiModels.AiMessage;
import com.seii.legal.data.entity.AiModels.AiWorkspaceDraft;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.Exercise;
import com.seii.legal.data.entity.GuideVersion;
import com.seii.legal.data.entity.TeachingClass;
import com.seii.legal.data.repository.AiRepository;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.data.repository.GuideRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.data.repository.TeachingAdminRepository;
import com.seii.legal.data.repository.TeachingRepository;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ChatRequest;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ChatResponse;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ConversationDetail;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ConversationSummary;
import com.seii.legal.function.dto.ai.AiAssistantDtos.MessageView;
import com.seii.legal.function.dto.ai.AiAssistantDtos.SaveWorkspaceCommand;
import com.seii.legal.function.dto.ai.AiAssistantDtos.StudentReviewPolicy;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ToolCallView;
import com.seii.legal.function.dto.ai.AiAssistantDtos.ToolResultRequest;
import com.seii.legal.function.dto.ai.AiAssistantDtos.WorkspaceView;
import com.seii.legal.function.support.AuthActionTemplate;
import com.seii.legal.function.support.AuthActionTemplate.AuthContext;
import com.seii.legal.function.support.GuideVersionRegistry;
import com.seii.legal.function.support.TeachingStatus;
import com.seii.legal.function.support.TimeFormats;
import com.seii.legal.function.support.ai.AiGateway;
import com.seii.legal.function.support.ai.AiGateway.ChatMessage;
import com.seii.legal.function.support.ai.AiGateway.Completion;
import com.seii.legal.function.support.ai.AiGateway.ToolCall;
import com.seii.legal.function.support.ai.AiGateway.ToolSpec;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AiConversationService {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String PROMPT_VERSION = "v1";
    private static final String GUIDE_ACTION = "GUIDE_CONTEXT";
    private static final String SITE_SCOPE_TYPE = "SITE";
    private static final String SITE_SCOPE_ID = "site";
    private static final String SITE_SCOPE_NAME = "网站介绍与法律咨询";
    private static final String SITE_CONTEXT_ACTION = "SITE_CONTEXT";
    private static final int GUIDE_TEXT_LIMIT = 60_000;
    private static final int TASK_DOCUMENT_TEXT_LIMIT = 40_000;

    private static final String SYSTEM_PROMPT = """
            你是“法律论证标注与教学支持系统”的 AI 助手。
            当前用户正在具体任务或练习中工作，请结合当前任务信息、原文、绑定指南与页面上下文回答，必须严格依据当前绑定指南内容推理，不能编造指南中没有的规则；指南不明确时明确说明“指南未明确”，不要硬猜。
            你只提供建议或通过工具填写当前页面表单/AI 标注栏，不能直接提交、最终确认或修改人工栏业务数据。
            回答使用中文，简洁说明理由；需要修改页面内容时调用已提供的工具，参数必须使用上下文中的真实 ID。
            """;

    private static final String SITE_SYSTEM_PROMPT = """
            你是“法律论证标注与教学支持系统”的 AI 助手，当前用户不在具体任务中。
            你的初始上下文是网站介绍，请据此帮助用户了解系统定位、身份角色、功能入口、任务流程与操作方式。
            你也可以进行一般法律问题的咨询与讨论：回答应清晰、审慎，区分法律规定、学理观点与一般信息，不编造法律条文、案例或系统功能；涉及具体案件结论时提醒用户咨询执业律师并仅供参考。
            当前没有任务上下文，不能调用任务工具，也不能修改任何业务数据。
            回答使用中文，条理清晰。
            """;

    private final AuthActionTemplate authTemplate;
    private final AiRepository aiRepository;
    private final AiProviderAppService providerService;
    private final AiGateway aiGateway;
    private final TaskRepository taskRepository;
    private final DocumentRepository documentRepository;
    private final GuideRepository guideRepository;
    private final GuideVersionRegistry guideVersionRegistry;
    private final GuideDocumentService guideDocumentService;
    private final TeachingRepository teachingRepository;
    private final TeachingAdminRepository teachingAdminRepository;

    public AiConversationService(
            AuthActionTemplate authTemplate,
            AiRepository aiRepository,
            AiProviderAppService providerService,
            AiGateway aiGateway,
            TaskRepository taskRepository,
            DocumentRepository documentRepository,
            GuideRepository guideRepository,
            GuideVersionRegistry guideVersionRegistry,
            GuideDocumentService guideDocumentService,
            TeachingRepository teachingRepository,
            TeachingAdminRepository teachingAdminRepository) {
        this.authTemplate = authTemplate;
        this.aiRepository = aiRepository;
        this.providerService = providerService;
        this.aiGateway = aiGateway;
        this.taskRepository = taskRepository;
        this.documentRepository = documentRepository;
        this.guideRepository = guideRepository;
        this.guideVersionRegistry = guideVersionRegistry;
        this.guideDocumentService = guideDocumentService;
        this.teachingRepository = teachingRepository;
        this.teachingAdminRepository = teachingAdminRepository;
    }

    @Transactional
    public AppResult<ChatResponse> chat(String credential, ChatRequest request) {
        if (request == null) {
            return AppResult.fail("请求不能为空");
        }
        return authTemplate.executeAuthenticated(credential, ctx -> {
            try {
                ScopeInfo scope = resolveScope(credential, ctx, request.scopeType(), request.scopeId(), request.action());
                AiConversation conversation = request.conversationId() == null || request.conversationId().isBlank()
                        ? null : aiRepository.findConversation(request.conversationId().trim()).orElse(null);
                if (conversation != null && !ctx.user().accountId().equals(conversation.accountId())) {
                    return AppResult.fail("无权访问该对话");
                }
                if (conversation == null) {
                    if (!scope.ok()) return AppResult.fail(scope.error());
                    String id = "aiconv_" + UUID.randomUUID().toString().replace("-", "");
                    LocalDateTime now = TimeFormats.now();
                    conversation = new AiConversation(id, ctx.user().accountId(),
                            ctx.user().identity().name(), scope.scopeType(), scope.scopeId(),
                            titleFor(scope, request.action(), request.message()), now, now, now);
                    aiRepository.saveConversation(conversation);
                    ensureInitialContext(id, credential, scope, ctx);
                } else if (!scope.scopeType().equals(conversation.scopeType())
                        || !scope.scopeId().equals(conversation.scopeId())) {
                    return AppResult.fail("对话与当前任务/练习不匹配");
                }
                String instruction = instructionFor(request.action());
                String messageText = request.message() == null || request.message().isBlank()
                        ? instruction : request.message().trim();
                String manifest = actionManifest(request, scope, ctx);
                LocalDateTime now = TimeFormats.now();
                aiRepository.saveMessage(new AiMessage(
                        "aim_" + UUID.randomUUID().toString().replace("-", ""),
                        conversation.conversationId(), aiRepository.nextMessageSeq(conversation.conversationId()),
                        "user", messageText, request.action(), manifest, null, null, null,
                        null, null, PROMPT_VERSION, null, now));
                aiRepository.touchConversation(conversation.conversationId(), now);
                return callModel(credential, ctx, conversation, scope, now);
            } catch (BusinessException exception) {
                return AppResult.fail(exception.getMessage());
            } catch (Exception exception) {
                return AppResult.fail(exception.getMessage() == null ? "AI 调用失败" : exception.getMessage());
            }
        });
    }

    @Transactional
    public AppResult<ChatResponse> toolResult(String credential, ToolResultRequest request) {
        if (request == null || request.conversationId() == null) {
            return AppResult.fail("缺少对话编号");
        }
        return authTemplate.executeAuthenticated(credential, ctx -> {
            try {
                AiConversation conversation = aiRepository.findConversation(request.conversationId()).orElse(null);
                if (conversation == null || !ctx.user().accountId().equals(conversation.accountId())) {
                    return AppResult.fail("对话不存在或无权访问");
                }
                List<AiMessage> messages = aiRepository.findMessages(conversation.conversationId());
                boolean matched = messages.stream().anyMatch(message -> "assistant".equals(message.role())
                        && message.toolCallsJson() != null && message.toolCallsJson().contains(request.toolCallId()));
                if (!matched) {
                    return AppResult.fail("工具调用不存在或已过期");
                }
                String resultJson = MAPPER.writeValueAsString(request.result());
                LocalDateTime now = TimeFormats.now();
                aiRepository.saveMessage(new AiMessage(
                        "aim_" + UUID.randomUUID().toString().replace("-", ""),
                        conversation.conversationId(), aiRepository.nextMessageSeq(conversation.conversationId()),
                        "tool", resultJson, "TOOL_RESULT", null, null, request.toolCallId(), null,
                        null, null, PROMPT_VERSION, null, now));
                aiRepository.touchConversation(conversation.conversationId(), now);
                ScopeInfo scope = scopeOf(conversation);
                return callModel(credential, ctx, conversation, scope, now);
            } catch (Exception exception) {
                return AppResult.fail(exception.getMessage() == null ? "AI 调用失败" : exception.getMessage());
            }
        });
    }

    private AppResult<ChatResponse> callModel(
            String credential, AuthContext ctx, AiConversation conversation, ScopeInfo scope, LocalDateTime now)
            throws Exception {
        AiProviderAppService.Resolved resolved = providerService.resolveProvider(ctx.user().accountId());
        String model = resolved.model();
        com.seii.legal.data.entity.AiModels.AiProvider provider = resolved.provider();
        com.seii.legal.data.entity.AiModels.AiProvider effective = new com.seii.legal.data.entity.AiModels.AiProvider(
                provider.providerId(), provider.ownerAccountId(), provider.name(), provider.adapterType(),
                provider.baseUrl(), provider.apiKeyEncrypted(), provider.apiKeyMask(), provider.models(),
                model, provider.enabled(), provider.globalDefault(), provider.extraConfigJson(),
                provider.createdBy(), provider.createdAt(), provider.updatedAt());
        List<ChatMessage> wire = buildWireMessages(conversation, scope, ctx);
        List<ToolSpec> tools = "TASK".equals(conversation.scopeType()) ? toolSpecs() : List.of();
        Completion completion = aiGateway.complete(effective, resolved.apiKey(), wire, tools);
        String assistantId = "aim_" + UUID.randomUUID().toString().replace("-", "");
        String toolCallsJson = completion.toolCalls() == null || completion.toolCalls().isEmpty()
                ? null : MAPPER.writeValueAsString(completion.toolCalls());
        AiMessage saved = new AiMessage(assistantId, conversation.conversationId(),
                aiRepository.nextMessageSeq(conversation.conversationId()), "assistant",
                completion.content(), "ASSISTANT", null, toolCallsJson, null,
                completion.reasoningContent(), completion.model() == null ? model : completion.model(),
                provider.providerId(), PROMPT_VERSION, completion.usageJson(), now);
        aiRepository.saveMessage(saved);
        aiRepository.touchConversation(conversation.conversationId(), now);
        List<ToolCallView> calls = toToolCallViews(toolCallsJson);
        return AppResult.ok(new ChatResponse(conversation.conversationId(), conversation.title(),
                toView(saved), calls, calls.isEmpty()));
    }

    private List<ChatMessage> buildWireMessages(AiConversation conversation, ScopeInfo scope, AuthContext ctx) {
        List<ChatMessage> wire = new ArrayList<>();
        boolean siteScope = SITE_SCOPE_TYPE.equals(conversation.scopeType()) || SITE_SCOPE_TYPE.equals(scope.scopeType());
        wire.add(ChatMessage.system(siteScope ? SITE_SYSTEM_PROMPT : SYSTEM_PROMPT));
        List<AiMessage> history = aiRepository.findMessages(conversation.conversationId());
        int total = 0;
        List<ChatMessage> converted = new ArrayList<>();
        for (AiMessage message : history) {
            if ("system".equals(message.role())
                    && (GUIDE_ACTION.equals(message.action()) || SITE_CONTEXT_ACTION.equals(message.action()))) {
                converted.add(ChatMessage.system(message.content() == null ? "" : message.content()));
            } else if ("user".equals(message.role())) {
                String content = message.content() == null ? "" : message.content();
                if (message.contextManifestJson() != null && !message.contextManifestJson().isBlank()) {
                    content = "【页面注入上下文】\n" + message.contextManifestJson() + "\n【指令】\n" + content;
                }
                converted.add(ChatMessage.user(content));
            } else if ("assistant".equals(message.role())) {
                List<ToolCall> calls = parseToolCalls(message.toolCallsJson());
                converted.add(ChatMessage.assistant(message.content(), calls, message.reasoningContent()));
            } else if ("tool".equals(message.role())) {
                converted.add(ChatMessage.tool(message.toolCallId(), message.content()));
            }
        }
        // 保留系统/指南上下文与最近消息，避免上下文无限增长且保持消息顺序
        int maxHistoryChars = 180000;
        int start = 0;
        total = 0;
        for (int i = converted.size() - 1; i >= 0; i--) {
            ChatMessage message = converted.get(i);
            int size = message.content() == null ? 0 : message.content().length();
            if (total + size > maxHistoryChars && "system".equals(message.role())) {
                continue;
            }
            if (total + size > maxHistoryChars && i < converted.size() - 6) {
                start = i + 1;
                break;
            }
            total += size;
        }
        for (int i = 0; i < converted.size(); i++) {
            ChatMessage message = converted.get(i);
            if (i >= start || "system".equals(message.role())) {
                wire.add(message);
            }
        }
        return wire;
    }

    private void ensureInitialContext(String conversationId, String credential, ScopeInfo scope, AuthContext ctx) {
        List<AiMessage> existing = aiRepository.findMessages(conversationId);
        boolean hasContext = existing.stream().anyMatch(message ->
                GUIDE_ACTION.equals(message.action()) || SITE_CONTEXT_ACTION.equals(message.action()));
        if (hasContext) {
            return;
        }
        boolean site = SITE_SCOPE_TYPE.equals(scope.scopeType());
        String contextText;
        String action;
        if (site) {
            contextText = buildSiteContext();
            action = SITE_CONTEXT_ACTION;
        } else {
            contextText = buildGuideContext(credential, scope.guideVersion());
            if ("TASK".equals(scope.scopeType())) {
                String taskContext = buildTaskContext(scope.scopeId(), ctx);
                if (!taskContext.isBlank()) {
                    contextText = taskContext + "\n\n" + contextText;
                }
            }
            action = GUIDE_ACTION;
        }
        LocalDateTime now = TimeFormats.now();
        aiRepository.saveMessage(new AiMessage(
                "aim_" + UUID.randomUUID().toString().replace("-", ""), conversationId,
                aiRepository.nextMessageSeq(conversationId), "system", contextText, action,
                null, null, null, null, null, null, PROMPT_VERSION, null, now));
    }

    private String buildSiteContext() {
        return """
                【网站介绍：法律论证标注与教学支持系统】
                一、系统定位
                本系统面向法律论证标注、裁定复核、专家咨询与法律教学，围绕裁判文书原文，对切分、命题要素、非命题要素、命题关系与论证图示进行结构化标注、仲裁与结果确认，并提供教学练习与 AI 辅助。
                二、身份与主要职责
                - 标注员：在标注任务中完成原文切分、要素标注（命题/非命题类型、子类型与理由）、命题关系标注与论证图示，提交本轮结果并接收退回修改通知。
                - 仲裁员：在裁定任务中比对标注差异并裁定、生成与修订裁定图示、进行图示审查与最终确认，必要时提交专家问题并查看专家回复。
                - 任务管理者：创建、发布、撤回与重开任务，维护任务指南与文书，查看全部任务与导出结果。
                - 领域专家：在专家问题页查看待回复问题，结合原文、标注结果、指南条款与裁定图示给出专家意见。
                - 教师与学生：教师维护知识点、学习材料与练习任务并查看班级学情；学生完成学习材料与练习作答，可获得 AI 切分点评（是否开启以练习设置为准）。
                - 管理员/单位管理员/教学管理员：维护账号申请与审批、单位与成员、标注指南、总体情况、班级与教学账号等。
                三、主要功能与流程
                - 标注指南：包含非命题要素、命题要素、关系类型与图示规则，任务可绑定指南版本；任务参与者可在页面中查看指南或完整指南。
                - 任务流程：一般经历切分与结构化标注轮次、全员提交后进入待裁定、裁定或退回修改、图示审查、最终确认；确认后结果只读。不同任务可按自身工作流启用免切分或直接结构化等流程。
                - 公共资源：所有身份可查看“资料阅读”（指南版本与规则速查）、“疑难问题文档”（按指南处理分歧的经验记录）与自己的“AI对话记录”；管理员可维护指南与疑难问题文档。
                - 协作交流：每个任务有讨论群，任务参与方可在群内发消息、引用原文片段与上传附件；AI 助手可辅助理解指南、分析标注内容、生成建议（结果需人工确认，不会直接提交或修改人工业务数据）。
                四、使用提示
                - 当用户进入具体任务工作页时，AI 助手会接入当前任务的任务信息、绑定指南与原文上下文，并结合页面提供的标注数据回答或生成建议。
                - 当用户不在具体任务中（如工作台、资料阅读、通知、管理页面等）时，AI 助手使用本网站介绍作为初始上下文，用于帮助了解系统功能与使用方式，也可进行一般法律问题的咨询和讨论。
                - AI 生成内容仅供参考，不替代正式法律意见；法律咨询请以现行法律法规与权威解释为准，涉及具体案件建议咨询执业律师。
                """;
    }

    private String buildTaskContext(String taskId, AuthContext ctx) {
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return "";
        }
        StringBuilder text = new StringBuilder("【当前任务上下文】\n");
        text.append("任务名称：").append(isBlank(task.name()) ? "未命名任务" : task.name()).append("\n");
        if (!isBlank(task.description())) {
            text.append("任务说明：").append(task.description()).append("\n");
        }
        text.append("当前身份：").append(identityLabel(ctx.user().identity())).append("\n");
        text.append("指南版本：").append(isBlank(task.guideVersion()) ? "未绑定" : task.guideVersion()).append("\n");
        if (task.status() != null) {
            text.append("任务状态：").append(task.status().name()).append("\n");
        }
        if (task.deadline() != null) {
            text.append("截止时间：").append(TimeFormats.format(task.deadline())).append("\n");
        }
        String documentId = task.documentId();
        if (!isBlank(documentId)) {
            Document doc = documentRepository.findById(documentId).orElse(null);
            if (doc != null) {
                text.append("文书标题：").append(isBlank(doc.title()) ? documentId : doc.title()).append("\n");
                if (!isBlank(doc.caseNo())) text.append("案号：").append(doc.caseNo()).append("\n");
                if (!isBlank(doc.documentType())) text.append("文书类型：").append(doc.documentType()).append("\n");
                String body = !isBlank(doc.reasonText()) ? doc.reasonText() : doc.content();
                if (!isBlank(body)) {
                    String trimmed = body.length() > TASK_DOCUMENT_TEXT_LIMIT
                            ? body.substring(0, TASK_DOCUMENT_TEXT_LIMIT) + "\n…（原文过长已截断）"
                            : body;
                    text.append("\n【文书原文（裁判理由）】\n").append(trimmed).append("\n");
                }
            }
        }
        return text.toString();
    }

    private static String identityLabel(com.seii.legal.common.enums.IdentityType identity) {
        if (identity == null) return "未知身份";
        return switch (identity.name()) {
            case "ADMIN" -> "总管理员";
            case "UNIT_ADMIN" -> "单位管理员";
            case "TEACHING_ADMIN" -> "教学管理员";
            case "TASK_MANAGER" -> "任务管理者";
            case "ANNOTATOR" -> "标注员";
            case "ARBITER" -> "仲裁员";
            case "EXPERT" -> "领域专家";
            case "TEACHER" -> "教师";
            case "STUDENT" -> "学生";
            default -> identity.name();
        };
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String buildGuideContext(String credential, String version) {
        StringBuilder text = new StringBuilder();
        text.append("【任务绑定指南】版本：").append(version == null ? "未绑定" : version).append("\n");
        GuideVersion guide = version == null ? null : guideVersionRegistry.find(version).orElse(null);
        if (guide != null) {
            text.append("适用范围：").append(guide.scope()).append("\n");
            text.append("非命题要素：").append(MAPPER.valueToTree(guide.nonPropositionTypes()).toString()).append("\n");
            text.append("命题要素：").append(MAPPER.valueToTree(guide.propositionTypes()).toString()).append("\n");
            text.append("关系类型：").append(MAPPER.valueToTree(guide.relationTypes()).toString()).append("\n");
            text.append("图示规则：").append(MAPPER.valueToTree(guide.diagramRules()).toString()).append("\n");
            AppResult<com.seii.legal.function.dto.publicquery.GuideDocumentView> doc =
                    guideDocumentService.preview(credential, version);
            if (doc.success() && doc.data() != null && doc.data().html() != null) {
                String plain = GuideDocumentRenderer.htmlToText(doc.data().html());
                if (plain.length() > GUIDE_TEXT_LIMIT) {
                    plain = plain.substring(0, GUIDE_TEXT_LIMIT) + "\n…（指南正文过长已截断）";
                }
                text.append("\n【指南完整正文】\n\n").append(plain);
            }
        }
        return text.toString();
    }

    private ScopeInfo resolveScope(String credential, AuthContext ctx, String scopeType, String scopeId, String action) {
        String type = scopeType == null ? "" : scopeType.trim().toUpperCase();
        String id = scopeId == null ? "" : scopeId.trim();
        if (SITE_SCOPE_TYPE.equals(type)) {
            if (!id.isEmpty() && !SITE_SCOPE_ID.equalsIgnoreCase(id)) {
                return ScopeInfo.error("无效的对话上下文");
            }
            if (action != null && !action.isBlank()) {
                return ScopeInfo.error("当前不在任务中，不能执行任务 AI 操作");
            }
            return ScopeInfo.site();
        }
        if ("TASK".equals(type)) {
            AnnotationTask task = taskRepository.findById(id).orElse(null);
            if (task == null) return ScopeInfo.error("任务不存在");
            String accountId = ctx.user().accountId();
            boolean participant = "ADMIN".equals(ctx.user().identity().name())
                    || accountId.equals(task.publisherId())
                    || accountId.equals(task.arbiterId())
                    || (task.annotatorIds() != null && task.annotatorIds().contains(accountId));
            if (!participant) return ScopeInfo.error("无权访问该任务的 AI 助手");
            return ScopeInfo.task(task);
        }
        if ("EXERCISE".equals(type)) {
            Exercise exercise = teachingRepository.findExercise(id).orElse(null);
            if (exercise == null) return ScopeInfo.error("练习任务不存在");
            if (!"STUDENT".equals(ctx.user().identity().name())) {
                return ScopeInfo.error("仅学生可使用练习 AI 点评");
            }
            TeachingClass clazz = teachingAdminRepository.findClassByStudentId(ctx.user().accountId()).orElse(null);
            if (clazz == null || !clazz.classId().equals(exercise.classId())) {
                return ScopeInfo.error("无权访问该练习任务");
            }
            if (!"STUDENT_CUT_REVIEW".equals(action) && action != null && !action.isBlank()) {
                return ScopeInfo.error("该练习不支持此 AI 操作");
            }
            String reason = reviewBlockedReason(ctx, exercise);
            if (reason != null) return ScopeInfo.error(reason);
            return ScopeInfo.exercise(exercise);
        }
        return ScopeInfo.error("缺少对话上下文");
    }

    private String reviewBlockedReason(AuthContext ctx, Exercise exercise) {
        if (!exercise.aiReviewEnabled()) {
            return "该练习未开启 AI 点评";
        }
        String timing = exercise.aiReviewTiming() == null ? "AFTER_SUBMIT" : exercise.aiReviewTiming().toUpperCase();
        if ("ALWAYS".equals(timing)) {
            return null;
        }
        if ("AFTER_PUBLISH".equals(timing)) {
            return exercise.answersPublished() ? null : "教师发布标准答案后才能使用 AI 点评";
        }
        List<AnswerRecord> answers = teachingRepository.findAnswers(ctx.user().accountId(), exercise.exerciseId());
        boolean submitted = answers.stream().anyMatch(answer -> !TeachingStatus.isDraft(answer.status()));
        return submitted ? null : "提交作答后才能使用 AI 点评";
    }

    @Transactional(readOnly = true)
    public AppResult<StudentReviewPolicy> exercisePolicy(String credential, String exerciseId) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            Exercise exercise = teachingRepository.findExercise(exerciseId).orElse(null);
            if (exercise == null) return AppResult.fail("练习任务不存在");
            String blocked = reviewBlockedReason(ctx, exercise);
            boolean enabled = exercise.aiReviewEnabled();
            String timing = exercise.aiReviewTiming() == null ? "AFTER_SUBMIT" : exercise.aiReviewTiming().toUpperCase();
            return AppResult.ok(new StudentReviewPolicy(enabled, timing, blocked == null,
                    blocked == null ? "" : blocked));
        });
    }

    private String instructionFor(String action) {
        if (action == null) return "请根据当前上下文回答用户问题。";
        return switch (action) {
            case "CUTTING_ANNOTATE" -> "请阅读原文和任务指南，只依据原文内容独立完成切分，为每个切分段写切分理由，并调用 set_ai_cutting_column 工具返回完整切分结果。切分必须覆盖原文，不要参考或修改人工标注栏。";
            case "ELEMENT_ANNOTATE", "STRUCTURED_ANNOTATE" -> "请基于原文、任务指南和任务统一切分段落，为每个固定段落判断要素类型（type）与子类型（subtype）并填写理由，只生成要素标注，不要生成任何命题关系，不要生成图示。调用 set_ai_element_column 工具返回 elements。不要参考或修改人工标注栏。";
            case "RELATION_ANNOTATE" -> "请基于任务指南和任务统一切分段落，并使用 pageContext.segments 中标注员已经填好的要素类型（type）与理由（reason）作为上下文，只为其中已标为命题的段落生成命题之间的关系（如支持/反对/组合/匹配/同一）。不要重新判断、生成或修改要素类型，不要生成或修改图示；关系成员 members 必须使用已有命题段落 ID（如 P1、P2），且只能调用 set_ai_relation_column 工具返回 relations。";
            case "ARBITRATION_REASON" -> "请依据任务指南分析当前冲突的标注差异，判断应采用的结果或需要说明的结论，并调用 fill_decision_draft 工具填写建议结果与裁定理由。";
            case "EXPERT_REPORT" -> "请依据任务指南和当前冲突信息生成提交专家的问题报告，调用 fill_expert_question 工具填写指南条款、冲突标签、标注员结果、备注和裁定理由。";
            case "STUDENT_CUT_REVIEW" -> "请依据指南和原文点评学生的切分作答：指出做得好的地方、遗漏或多余的切分点、与规则不一致之处以及改进建议；只点评，不直接修改答案。";
            default -> "请根据当前上下文回答用户问题，需要填写表单时调用工具。";
        };
    }

    private String titleFor(ScopeInfo scope, String action, String message) {
        String name = scope.name() == null ? "" : scope.name();
        String label = switch (action == null ? "" : action) {
            case "CUTTING_ANNOTATE" -> "切分 AI 标注";
            case "ELEMENT_ANNOTATE", "STRUCTURED_ANNOTATE" -> "要素 AI 标注";
            case "RELATION_ANNOTATE" -> "关系 AI 标注";
            case "ARBITRATION_REASON" -> "AI 裁定理由";
            case "EXPERT_REPORT" -> "专家问题报告";
            case "STUDENT_CUT_REVIEW" -> "AI 切分点评";
            default -> message == null || message.isBlank() ? "AI 对话" : message.trim().substring(0, Math.min(40, message.trim().length()));
        };
        String title = (name.isBlank() ? "" : name + " · ") + label;
        return title.length() > 240 ? title.substring(0, 240) : title;
    }

    private String actionManifest(ChatRequest request, ScopeInfo scope, AuthContext ctx) throws Exception {
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("scopeType", scope.scopeType());
        manifest.put("scopeId", scope.scopeId());
        manifest.put("scopeName", scope.name());
        manifest.put("guideVersion", scope.guideVersion());
        manifest.put("identity", ctx.user().identity().name());
        manifest.put("action", request.action());
        manifest.put("targetId", request.targetId());
        manifest.put("pageContext", request.pageContext());
        return MAPPER.writeValueAsString(manifest);
    }

    private List<ToolSpec> toolSpecs() {
        List<ToolSpec> tools = new ArrayList<>();
        tools.add(new ToolSpec("set_ai_cutting_column",
                "将 AI 独立生成的切分结果写入 AI 标注栏（不修改人工栏）。每个切分段必须包含 text 和非空 cutReason，按原文顺序完整覆盖原文。",
                schema(Map.of(
                        "segments", mapOf("type", "array", "items", objectSchema(
                                property("text", "string", "原文片段文本"),
                                property("cutReason", "string", "切分理由（必填）")))
                ), List.of("segments"))));
        tools.add(new ToolSpec("set_ai_element_column",
                "将 AI 独立生成的要素标注建议写入 AI 要素栏（只返回 elements，不生成关系、不修改人工标注栏）。每个固定段落必须给出 segmentId、type 和 reason。",
                schema(Map.of(
                        "elements", mapOf("type", "array", "items", objectSchema(
                                property("segmentId", "string", "段落 ID"),
                                property("type", "string", "要素基础代码，如 SF/GF/SM/GM 或非命题代码 IS/AS/SS/JG/JD/Non-O"),
                                property("subtype", "string", "最终要素/子类型代码，可为空字符串"),
                                property("reason", "string", "标注理由（必填）")))
                ), List.of("elements"))));
        tools.add(new ToolSpec("set_ai_relation_column",
                "将 AI 根据已填好的要素上下文生成的命题关系建议写入 AI 关系栏（只返回 relations，不修改要素、不生成图示）。members 必须是已存在的命题段落 ID 数组（至少 2 个）。",
                schema(Map.of(
                        "relations", mapOf("type", "array", "items", objectSchema(
                                property("id", "string", "关系编号，可空"),
                                property("type", "string", "关系类型 S/A/J/M/I"),
                                mapOf("members", mapOf("type", "array", "items", Map.of("type", "string"))),
                                property("formal", "string", "形式化表达")))
                ), List.of("relations"))));
        tools.add(new ToolSpec("fill_decision_draft",
                "把 AI 对当前冲突的裁定建议填入仲裁员当前打开的裁定表单（用户仍需自行确认保存）。",
                schema(Map.of(
                        "conflictId", scalarString("冲突 ID"),
                        "selectedAnnotatorId", scalarString("采用的标注员 ID，可空"),
                        "result", scalarString("建议裁定结果，可空"),
                        "reason", scalarString("裁定理由（必填）")
                ), List.of("conflictId", "reason"))));
        tools.add(new ToolSpec("fill_expert_question",
                "把生成的问题报告填入当前提交专家表单。",
                schema(Map.of(
                        "guideClause", scalarString("涉及的指南条款/依据"),
                        "conflictLabel", scalarString("冲突标签"),
                        "annotatorResults", scalarString("标注员结果概述"),
                        "note", scalarString("需要专家回答的问题说明"),
                        "reason", scalarString("仲裁员裁定理由草稿")
                ), List.of("guideClause", "conflictLabel", "note"))));
        return tools;
    }

    private static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", "object");
        map.put("properties", properties);
        map.put("required", required);
        map.put("additionalProperties", false);
        return map;
    }

    private static Map<String, Object> objectSchema(Map<String, Object>... properties) {
        Map<String, Object> props = new LinkedHashMap<>();
        for (Map<String, Object> property : properties) {
            props.putAll(property);
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", "object");
        map.put("properties", props);
        return map;
    }

    private static Map<String, Object> property(String name, String type, String description) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("type", type);
        value.put("description", description);
        return Map.of(name, value);
    }

    private static Map<String, Object> scalarString(String description) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("type", "string");
        value.put("description", description);
        return value;
    }

    private static Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }

    private List<ToolCall> parseToolCalls(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return MAPPER.readValue(json, new TypeReference<List<ToolCall>>() {});
        } catch (Exception exception) {
            return List.of();
        }
    }

    private List<ToolCallView> toToolCallViews(String json) {
        return parseToolCalls(json).stream()
                .map(call -> new ToolCallView(call.id(), call.name(), call.arguments()))
                .toList();
    }

    private MessageView toView(AiMessage message) {
        return new MessageView(message.messageId(), message.seq(), message.role(), message.content(),
                message.action(), toToolCallViews(message.toolCallsJson()), message.toolCallId(),
                message.model(), message.createdAt());
    }

    @Transactional(readOnly = true)
    public AppResult<PageResult<ConversationSummary>> listConversations(
            String credential, String identity, String scopeType, String scopeId, Integer page, Integer size) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            String accountId = ctx.user().accountId();
            int safePage = PageResult.normalizePage(page);
            int safeSize = PageResult.normalizeSize(size);
            PageResult<AiConversation> found = aiRepository.findConversations(accountId,
                    blankToNull(identity), blankToNull(scopeType), blankToNull(scopeId), safePage, safeSize);
            List<ConversationSummary> views = found.records().stream()
                    .map(conversation -> summary(conversation, false))
                    .toList();
            return AppResult.ok(new PageResult<>(views, found.total(), found.page(), found.size()));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<ConversationDetail> detail(String credential, String conversationId) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            AiConversation conversation = aiRepository.findConversation(conversationId).orElse(null);
            if (conversation == null || !ctx.user().accountId().equals(conversation.accountId())) {
                return AppResult.fail("对话不存在或无权访问");
            }
            List<MessageView> messages = aiRepository.findMessages(conversationId).stream()
                    .filter(message -> !GUIDE_ACTION.equals(message.action()) && !"system".equals(message.role()))
                    .map(this::toView)
                    .toList();
            return AppResult.ok(new ConversationDetail(summary(conversation, false), messages));
        });
    }

    @Transactional(readOnly = true)
    public AppResult<Map<String, Object>> exportConversation(String credential, String conversationId) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            AiConversation conversation = aiRepository.findConversation(conversationId).orElse(null);
            if (conversation == null || !ctx.user().accountId().equals(conversation.accountId())) {
                return AppResult.fail("对话不存在或无权访问");
            }
            Map<String, Object> export = new LinkedHashMap<>();
            export.put("schemaVersion", 1);
            export.put("exportedAt", TimeFormats.format(TimeFormats.now()));
            export.put("conversation", conversation);
            List<Map<String, Object>> messages = new ArrayList<>();
            for (AiMessage message : aiRepository.findMessages(conversationId)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("messageId", message.messageId());
                item.put("seq", message.seq());
                item.put("role", message.role());
                item.put("content", message.content());
                item.put("action", message.action());
                item.put("contextManifest", parseJsonOrText(message.contextManifestJson()));
                item.put("toolCalls", parseJsonOrText(message.toolCallsJson()));
                item.put("toolCallId", message.toolCallId());
                item.put("reasoningContent", message.reasoningContent());
                item.put("model", message.model());
                item.put("providerId", message.providerId());
                item.put("promptVersion", message.promptVersion());
                item.put("usage", parseJsonOrText(message.usageJson()));
                item.put("createdAt", message.createdAt() == null ? null : TimeFormats.format(message.createdAt()));
                messages.add(item);
            }
            export.put("messages", messages);
            return AppResult.ok(export);
        });
    }

    private ConversationSummary summary(AiConversation conversation, boolean withPreview) {
        String preview = aiRepository.lastMessagePreview(conversation.conversationId()).orElse("");
        preview = preview.replaceAll("\\s+", " ").trim();
        if (preview.length() > 100) preview = preview.substring(0, 100) + "…";
        return new ConversationSummary(
                conversation.conversationId(), conversation.title(), conversation.identity(),
                conversation.scopeType(), conversation.scopeId(), scopeName(conversation.scopeType(), conversation.scopeId()),
                conversation.createdAt(), conversation.updatedAt(), conversation.lastMessageAt(),
                aiRepository.countChatMessages(conversation.conversationId()),
                preview);
    }

    private String scopeName(String scopeType, String scopeId) {
        if ("TASK".equals(scopeType)) {
            return taskRepository.findById(scopeId).map(AnnotationTask::name).orElse(scopeId);
        }
        if ("EXERCISE".equals(scopeType)) {
            return teachingRepository.findExercise(scopeId).map(Exercise::name).orElse(scopeId);
        }
        if (SITE_SCOPE_TYPE.equals(scopeType)) {
            return SITE_SCOPE_NAME;
        }
        return scopeId;
    }

    @Transactional(readOnly = true)
    public AppResult<WorkspaceView> workspace(String credential, String taskId, String documentId, String roundType) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            String identity = ctx.user().identity().name();
            AiWorkspaceDraft draft = aiRepository.findWorkspace(
                    ctx.user().accountId(), identity, safe(taskId), safe(documentId), safe(roundType).toUpperCase())
                    .orElse(null);
            return AppResult.ok(draft == null ? new WorkspaceView(null, null)
                    : new WorkspaceView(draft.contentJson(), draft.updatedAt()));
        });
    }

    @Transactional
    public AppResult<WorkspaceView> saveWorkspace(String credential, SaveWorkspaceCommand command) {
        return authTemplate.executeAuthenticated(credential, ctx -> {
            if (command == null || blankToNull(command.taskId()) == null
                    || blankToNull(command.documentId()) == null || blankToNull(command.roundType()) == null) {
                return AppResult.fail("缺少 AI 工作区参数");
            }
            LocalDateTime now = TimeFormats.now();
            AiWorkspaceDraft draft = new AiWorkspaceDraft(
                    ctx.user().accountId(), ctx.user().identity().name(),
                    command.taskId().trim(), command.documentId().trim(), command.roundType().trim().toUpperCase(),
                    command.contentJson() == null ? "{}" : command.contentJson(), now);
            aiRepository.saveWorkspace(draft);
            return AppResult.ok(new WorkspaceView(draft.contentJson(), now));
        });
    }

    private Object parseJsonOrText(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return MAPPER.readValue(value, Object.class);
        } catch (Exception exception) {
            return value;
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private interface ScopeInfo {
        boolean ok();
        String error();
        String scopeType();
        String scopeId();
        String name();
        String guideVersion();

        static ScopeInfo error(String message) {
            return new ErrorScope(message);
        }

        static ScopeInfo task(AnnotationTask task) {
            return new TaskScope(task);
        }

        static ScopeInfo exercise(Exercise exercise) {
            return new ExerciseScope(exercise);
        }

        static ScopeInfo site() {
            return new SiteScope();
        }
    }

    private record SiteScope() implements ScopeInfo {
        public boolean ok() { return true; }
        public String error() { return ""; }
        public String scopeType() { return SITE_SCOPE_TYPE; }
        public String scopeId() { return SITE_SCOPE_ID; }
        public String name() { return SITE_SCOPE_NAME; }
        public String guideVersion() { return null; }
    }

    private record ErrorScope(String error) implements ScopeInfo {
        public boolean ok() { return false; }
        public String scopeType() { return ""; }
        public String scopeId() { return ""; }
        public String name() { return ""; }
        public String guideVersion() { return null; }
    }

    private record TaskScope(AnnotationTask task) implements ScopeInfo {
        public boolean ok() { return true; }
        public String error() { return ""; }
        public String scopeType() { return "TASK"; }
        public String scopeId() { return task.taskId(); }
        public String name() { return task.name(); }
        public String guideVersion() { return task.guideVersion(); }
    }

    private record ExerciseScope(Exercise exercise) implements ScopeInfo {
        public boolean ok() { return true; }
        public String error() { return ""; }
        public String scopeType() { return "EXERCISE"; }
        public String scopeId() { return exercise.exerciseId(); }
        public String name() { return exercise.name(); }
        public String guideVersion() { return exercise.guideVersion(); }
    }

    private static ScopeInfo scopeOf(AiConversation conversation) {
        return new ScopeInfo() {
            public boolean ok() { return true; }
            public String error() { return ""; }
            public String scopeType() { return conversation.scopeType(); }
            public String scopeId() { return conversation.scopeId(); }
            public String name() { return conversation.title(); }
            public String guideVersion() { return null; }
        };
    }
}
