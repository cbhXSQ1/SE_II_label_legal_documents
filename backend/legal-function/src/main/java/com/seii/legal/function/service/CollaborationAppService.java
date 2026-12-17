package com.seii.legal.function.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.AccountStatus;
import com.seii.legal.common.enums.IdentityType;
import com.seii.legal.common.enums.LoginUser;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.entity.Account;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.repository.AccountRepository;
import com.seii.legal.data.repository.SessionRepository;
import com.seii.legal.data.repository.TaskRepository;
import com.seii.legal.function.dto.collab.ChatAttachmentView;
import com.seii.legal.function.dto.collab.ChatGroupView;
import com.seii.legal.function.dto.collab.ChatMessageView;
import com.seii.legal.function.dto.collab.ChatQuote;
import com.seii.legal.function.dto.collab.DifficultQuestionCommand;
import com.seii.legal.function.dto.collab.DifficultQuestionView;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 任务协作：手工疑难问题记录与任务讨论群聊（标注员、仲裁员、专家均可查看与发言）。
 */
@Service
public class CollaborationAppService {

    private static final int MAX_SOURCE_TEXT = 10000;
    private static final int MAX_DESCRIPTION = 5000;
    private static final int MAX_HANDLING = 5000;
    private static final int MAX_CHAT_TEXT = 5000;
    private static final int MAX_QUOTE_TEXT = 4000;
    private static final int MAX_FILE_COUNT = 5;
    private static final long MAX_FILE_SIZE = 8L * 1024 * 1024;
    private static final long MAX_TOTAL_SIZE = 24L * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final SessionRepository sessionRepository;
    private final AccountRepository accountRepository;
    private final TaskRepository taskRepository;
    private final ObjectMapper objectMapper;

    public CollaborationAppService(
            JdbcTemplate jdbc,
            SessionRepository sessionRepository,
            AccountRepository accountRepository,
            TaskRepository taskRepository,
            ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.sessionRepository = sessionRepository;
        this.accountRepository = accountRepository;
        this.taskRepository = taskRepository;
        this.objectMapper = objectMapper;
    }

    private record Actor(LoginUser user, Account account) {
    }

    private Actor actor(String credential) {
        if (credential == null || credential.isBlank()) {
            return null;
        }
        LoginUser user = sessionRepository.findByCredential(credential).orElse(null);
        if (user == null) {
            return null;
        }
        Account account = accountRepository.findById(user.accountId()).orElse(null);
        if (account == null || account.status() != AccountStatus.ENABLED) {
            return null;
        }
        return new Actor(user, account);
    }

    private String accessibleTaskId(Actor actor, String taskId) {
        if (actor == null || actor.user() == null || actor.user().identity() == null) {
            return "登录失效，请重新登录";
        }
        if (taskId == null || taskId.isBlank()) {
            return "缺少任务参数";
        }
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return "任务不存在";
        }
        String accountId = actor.account().accountId();
        IdentityType identity = actor.user().identity();
        if (identity == IdentityType.ARBITER
                && (accountId.equals(task.arbiterId())
                || accountId.equals(task.effectiveFinalReviewerId()))) {
            return null;
        }
        if (identity == IdentityType.ANNOTATOR
                && task.annotatorIds() != null && task.annotatorIds().contains(accountId)) {
            return null;
        }
        if (identity == IdentityType.EXPERT) {
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM expert_question WHERE task_id=? AND expert_id=?",
                    Integer.class, taskId, accountId);
            if (count != null && count > 0) {
                return null;
            }
        }
        return "无权访问该任务";
    }

    private String roleLabel(Actor actor, AnnotationTask task) {
        if (actor == null || task == null) {
            return "";
        }
        String accountId = actor.account().accountId();
        if (actor.user().identity() == IdentityType.ARBITER && accountId.equals(task.arbiterId())) {
            return "仲裁员";
        }
        if (actor.user().identity() == IdentityType.ARBITER
                && accountId.equals(task.effectiveFinalReviewerId())) {
            return "最终审核员";
        }
        if (task.annotatorIds() != null && task.annotatorIds().contains(accountId)) {
            return "标注员";
        }
        if (actor.user().identity() == IdentityType.EXPERT) {
            return "领域专家";
        }
        return "";
    }

    // ==================== 疑难问题 ====================

    @Transactional(readOnly = true)
    public AppResult<List<DifficultQuestionView>> difficultQuestions(
            String credential, String taskId, String documentId) {
        Actor actor = actor(credential);
        if (actor == null) {
            return AppResult.fail("登录失效，请重新登录");
        }
        String denied = accessibleTaskId(actor, taskId);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT q.*, d.title AS document_title
                FROM task_difficult_question q
                LEFT JOIN legal_document d ON d.document_id = q.document_id
                WHERE q.task_id = ?
                """);
        args.add(taskId);
        if (documentId != null && !documentId.isBlank()) {
            sql.append(" AND q.document_id = ?");
            args.add(documentId);
        }
        sql.append(" ORDER BY q.created_at DESC, q.question_id DESC");
        List<DifficultQuestionView> rows = jdbc.query(sql.toString(),
                (rs, index) -> difficultView(rs), args.toArray());
        return AppResult.ok(enrichCreatorNames(rows));
    }

    @Transactional
    public AppResult<DifficultQuestionView> createDifficultQuestion(
            String credential, DifficultQuestionCommand command) {
        Actor actor = actor(credential);
        if (actor == null) {
            return AppResult.fail("登录失效，请重新登录");
        }
        if (command == null || command.taskId() == null || command.taskId().isBlank()) {
            return AppResult.fail("缺少任务参数");
        }
        String denied = accessibleTaskId(actor, command.taskId());
        if (denied != null) {
            return AppResult.fail(denied);
        }
        String validation = validateDifficult(actor, command, null);
        if (validation != null) {
            return AppResult.fail(validation);
        }
        String id = UUID.randomUUID().toString();
        LocalDateTime now = LocalDateTime.now();
        String documentId = resolveDocumentId(actor, command);
        jdbc.update("""
                INSERT INTO task_difficult_question
                    (question_id, task_id, document_id, source_start, source_end, source_text,
                     description, handling_method, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, command.taskId(), documentId, command.start(), command.end(),
                trimToNull(command.sourceText()), command.description().trim(),
                trimToNull(command.handlingMethod()), actor.account().accountId(), now);
        return loadDifficult(id);
    }

    @Transactional
    public AppResult<DifficultQuestionView> updateDifficultQuestion(
            String credential, String questionId, DifficultQuestionCommand command) {
        Actor actor = actor(credential);
        if (actor == null) {
            return AppResult.fail("登录失效，请重新登录");
        }
        Map<String, Object> existing = findDifficultRow(questionId);
        if (existing == null) {
            return AppResult.fail("疑难问题不存在");
        }
        String taskId = String.valueOf(existing.get("task_id"));
        String denied = accessibleTaskId(actor, taskId);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        String documentId = command != null && !isBlank(command.documentId())
                ? command.documentId() : String.valueOf(existing.get("document_id"));
        Integer start = command != null && command.start() != null
                ? command.start() : (Integer) existing.get("source_start");
        Integer end = command != null && command.end() != null
                ? command.end() : (Integer) existing.get("source_end");
        String sourceText = command != null && command.sourceText() != null
                ? trimToNull(command.sourceText()) : (String) existing.get("source_text");
        String description = command != null && command.description() != null
                ? command.description().trim() : (String) existing.get("description");
        String handling = command != null && command.handlingMethod() != null
                ? trimToNull(command.handlingMethod()) : (String) existing.get("handling_method");
        DifficultQuestionCommand merged = new DifficultQuestionCommand(
                taskId, documentId, start, end, sourceText, description, handling);
        String validation = validateDifficult(actor, merged, questionId);
        if (validation != null) {
            return AppResult.fail(validation);
        }
        jdbc.update("""
                UPDATE task_difficult_question
                SET document_id=?, source_start=?, source_end=?, source_text=?,
                    description=?, handling_method=?, updated_by=?, updated_at=?
                WHERE question_id=?
                """, documentId, start, end, sourceText, description, handling,
                actor.account().accountId(), LocalDateTime.now(), questionId);
        return loadDifficult(questionId);
    }

    @Transactional
    public AppResult<Void> deleteDifficultQuestion(String credential, String questionId) {
        Actor actor = actor(credential);
        if (actor == null) {
            return AppResult.fail("登录失效，请重新登录");
        }
        Map<String, Object> existing = findDifficultRow(questionId);
        if (existing == null) {
            return AppResult.fail("疑难问题不存在");
        }
        String taskId = String.valueOf(existing.get("task_id"));
        String denied = accessibleTaskId(actor, taskId);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        String createdBy = String.valueOf(existing.get("created_by"));
        if (!actor.account().accountId().equals(createdBy)
                && actor.user().identity() != IdentityType.ARBITER) {
            return AppResult.fail("只有记录人或仲裁员可以删除疑难问题");
        }
        jdbc.update("DELETE FROM task_difficult_question WHERE question_id=?", questionId);
        return AppResult.ok(null);
    }

    private String validateDifficult(Actor actor, DifficultQuestionCommand command, String editingId) {
        if (command == null || isBlank(command.taskId())) {
            return "缺少任务参数";
        }
        AnnotationTask task = taskRepository.findById(command.taskId()).orElse(null);
        if (task == null) {
            return "任务不存在";
        }
        String docId = resolveDocumentId(actor, command);
        if (isBlank(docId) || !docId.equals(task.documentId())) {
            return "请选择当前任务对应的文书";
        }
        // 专家只能在待回复的专家问题上下文中填写疑难问题记录；问题回复后不再允许新增/修改
        if (actor.user().identity() == IdentityType.EXPERT) {
            Integer pending = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM expert_question WHERE task_id=? AND expert_id=? AND status='PENDING'",
                    Integer.class, command.taskId(), actor.account().accountId());
            if (pending == null || pending <= 0) {
                return "该任务没有待回复的专家问题，不能填写或修改疑难问题记录";
            }
        }
        if (isBlank(command.sourceText())) {
            return "请填写原文段";
        }
        if (isBlank(command.description())) {
            return "请填写问题描述";
        }
        if (command.sourceText().length() > MAX_SOURCE_TEXT) {
            return "原文段过长";
        }
        if (command.description().length() > MAX_DESCRIPTION) {
            return "问题描述不能超过 " + MAX_DESCRIPTION + " 字";
        }
        if (command.handlingMethod() != null && command.handlingMethod().length() > MAX_HANDLING) {
            return "处理方法不能超过 " + MAX_HANDLING + " 字";
        }
        if (command.start() != null && command.end() != null
                && command.start() >= 0 && command.end() > command.start()) {
            String text = taskDocumentText(docId);
            if (text != null && command.end() > text.length()) {
                return "原文区间超出文书范围";
            }
        }
        return null;
    }

    private String resolveDocumentId(Actor actor, DifficultQuestionCommand command) {
        if (command == null) {
            return null;
        }
        if (!isBlank(command.documentId())) {
            return command.documentId();
        }
        return null;
    }

    private String taskDocumentText(String documentId) {
        if (isBlank(documentId)) {
            return "";
        }
        return jdbc.query("SELECT COALESCE(NULLIF(reason_text,''), content) AS body FROM legal_document WHERE document_id=?",
                (rs, index) -> rs.getString("body"), documentId).stream().findFirst().orElse("");
    }

    private Map<String, Object> findDifficultRow(String questionId) {
        if (isBlank(questionId)) {
            return null;
        }
        return jdbc.queryForList("SELECT * FROM task_difficult_question WHERE question_id=?", questionId)
                .stream().findFirst().orElse(null);
    }

    private AppResult<DifficultQuestionView> loadDifficult(String questionId) {
        List<DifficultQuestionView> rows = jdbc.query("""
                SELECT q.*, d.title AS document_title
                FROM task_difficult_question q
                LEFT JOIN legal_document d ON d.document_id = q.document_id
                WHERE q.question_id = ?
                """, (rs, index) -> difficultView(rs), questionId);
        if (rows.isEmpty()) {
            return AppResult.fail("疑难问题不存在");
        }
        List<DifficultQuestionView> enriched = enrichCreatorNames(rows);
        return AppResult.ok(enriched.get(0));
    }

    private DifficultQuestionView difficultView(ResultSet rs) throws SQLException {
        return new DifficultQuestionView(
                rs.getString("question_id"),
                rs.getString("task_id"),
                rs.getString("document_id"),
                rs.getString("document_title"),
                (Integer) rs.getObject("source_start"),
                (Integer) rs.getObject("source_end"),
                rs.getString("source_text"),
                rs.getString("description"),
                rs.getString("handling_method"),
                rs.getString("created_by"),
                null,
                rs.getObject("created_at", LocalDateTime.class),
                rs.getString("updated_by"),
                null,
                rs.getObject("updated_at", LocalDateTime.class));
    }

    private List<DifficultQuestionView> enrichCreatorNames(List<DifficultQuestionView> rows) {
        Map<String, String> names = new HashMap<>();
        for (DifficultQuestionView row : rows) {
            if (row.createdBy() != null) names.put(row.createdBy(), row.createdBy());
            if (row.updatedBy() != null) names.put(row.updatedBy(), row.updatedBy());
        }
        for (Map.Entry<String, Account> entry : accountRepository.findByIds(names.keySet()).entrySet()) {
            if (entry.getValue() != null && !isBlank(entry.getValue().name())) {
                names.put(entry.getKey(), entry.getValue().name());
            }
        }
        List<DifficultQuestionView> result = new ArrayList<>();
        for (DifficultQuestionView row : rows) {
            result.add(new DifficultQuestionView(
                    row.questionId(), row.taskId(), row.documentId(), row.documentTitle(),
                    row.start(), row.end(), row.sourceText(), row.description(), row.handlingMethod(),
                    row.createdBy(), names.getOrDefault(row.createdBy(), row.createdBy()),
                    row.createdAt(), row.updatedBy(),
                    row.updatedBy() == null ? null : names.getOrDefault(row.updatedBy(), row.updatedBy()),
                    row.updatedAt()));
        }
        return result;
    }

    // ==================== 任务讨论 ====================

    /** 当前账号可进入的任务讨论群：只返回自己实际参与的任务，不暴露其他任务群。 */
    @Transactional(readOnly = true)
    public AppResult<List<ChatGroupView>> chatGroups(String credential) {
        Actor actor = actor(credential);
        if (actor == null) {
            return AppResult.fail("登录失效，请重新登录");
        }
        String accountId = actor.account().accountId();
        IdentityType identity = actor.user().identity();
        Map<String, ChatGroupView> groups = new LinkedHashMap<>();
        if (identity == IdentityType.ARBITER) {
            addChatGroups(groups, actor, taskRepository.findByArbiter(accountId, 1, 100));
        } else if (identity == IdentityType.ANNOTATOR) {
            addChatGroups(groups, actor, taskRepository.findByAnnotator(accountId, 1, 100));
        } else if (identity == IdentityType.EXPERT) {
            List<String> taskIds = jdbc.queryForList(
                    "SELECT DISTINCT task_id FROM expert_question WHERE expert_id=? ORDER BY task_id",
                    String.class, accountId);
            for (String taskId : taskIds) {
                if (isBlank(taskId)) continue;
                taskRepository.findById(taskId).ifPresent(task -> addChatGroup(groups, actor, task));
            }
        }
        return AppResult.ok(enrichLatestMessages(groups));
    }

    // 给任务群补充最新一条消息标识，供前端轮询判断是否有新消息（未读小红点）。
    private List<ChatGroupView> enrichLatestMessages(Map<String, ChatGroupView> groups) {
        if (groups == null || groups.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(groups.size(), "?"));
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT m.task_id, m.message_id, m.sender_id, m.created_at FROM task_chat_message m "
                        + "WHERE m.task_id IN (" + placeholders + ") AND NOT EXISTS ("
                        + "SELECT 1 FROM task_chat_message n WHERE n.task_id = m.task_id AND ("
                        + "n.created_at > m.created_at OR (n.created_at = m.created_at AND n.message_id > m.message_id)))",
                groups.keySet().toArray());
        Map<String, Map<String, Object>> latest = new HashMap<>();
        for (Map<String, Object> row : rows) {
            latest.put(String.valueOf(row.get("task_id")), row);
        }
        List<ChatGroupView> result = new ArrayList<>();
        for (ChatGroupView group : groups.values()) {
            Map<String, Object> row = latest.get(group.taskId());
            if (row == null) {
                result.add(group);
                continue;
            }
            String messageId = row.get("message_id") == null ? null : String.valueOf(row.get("message_id"));
            String senderId = row.get("sender_id") == null ? null : String.valueOf(row.get("sender_id"));
            result.add(new ChatGroupView(group.taskId(), group.taskName(), group.role(),
                    messageId, senderId, toDateTime(row.get("created_at"))));
        }
        return result;
    }

    private void addChatGroups(Map<String, ChatGroupView> groups, Actor actor, PageResult<AnnotationTask> page) {
        if (page == null || page.records() == null) return;
        for (AnnotationTask task : page.records()) {
            addChatGroup(groups, actor, task);
        }
    }

    private void addChatGroup(Map<String, ChatGroupView> groups, Actor actor, AnnotationTask task) {
        if (task == null || isBlank(task.taskId()) || groups.containsKey(task.taskId())) return;
        String name = isBlank(task.name()) ? task.taskId() : task.name();
        groups.put(task.taskId(), new ChatGroupView(task.taskId(), name, roleLabel(actor, task), null, null, null));
    }

    @Transactional(readOnly = true)
    public AppResult<List<ChatMessageView>> chatMessages(String credential, String taskId) {
        Actor actor = actor(credential);
        if (actor == null) {
            return AppResult.fail("登录失效，请重新登录");
        }
        String denied = accessibleTaskId(actor, taskId);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT * FROM task_chat_message WHERE task_id=?
                ORDER BY created_at ASC, message_id ASC
                """, taskId);
        if (rows.isEmpty()) {
            return AppResult.ok(List.of());
        }
        List<String> messageIds = rows.stream().map(row -> String.valueOf(row.get("message_id"))).toList();
        Map<String, List<ChatAttachmentView>> attachments = chatAttachments(messageIds);
        Map<String, String> names = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String sender = String.valueOf(row.get("sender_id"));
            names.putIfAbsent(sender, sender);
        }
        for (Map.Entry<String, Account> entry : accountRepository.findByIds(names.keySet()).entrySet()) {
            if (entry.getValue() != null && !isBlank(entry.getValue().name())) {
                names.put(entry.getKey(), entry.getValue().name());
            }
        }
        List<ChatMessageView> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String messageId = String.valueOf(row.get("message_id"));
            String senderId = String.valueOf(row.get("sender_id"));
            String quoteText = (String) row.get("quote_text");
            ChatQuote quote = quoteText == null || quoteText.isBlank() ? null : new ChatQuote(
                    (String) row.get("quote_document_id"),
                    (Integer) row.get("quote_start"),
                    (Integer) row.get("quote_end"),
                    quoteText);
            Account senderAccount = accountRepository.findById(senderId).orElse(null);
            String role = senderRole(senderAccount, task);
            result.add(new ChatMessageView(
                    messageId, taskId, senderId,
                    names.getOrDefault(senderId, senderId),
                    role,
                    (String) row.get("content"),
                    quote,
                    attachments.getOrDefault(messageId, List.of()),
                    toDateTime(row.get("created_at"))));
        }
        return AppResult.ok(result);
    }

    @Transactional
    public AppResult<ChatMessageView> sendChatMessage(
            String credential, String taskId, String content, String quoteJson, List<MultipartFile> files) {
        Actor actor = actor(credential);
        if (actor == null) {
            return AppResult.fail("登录失效，请重新登录");
        }
        String denied = accessibleTaskId(actor, taskId);
        if (denied != null) {
            return AppResult.fail(denied);
        }
        String text = content == null ? "" : content.trim();
        if (text.length() > MAX_CHAT_TEXT) {
            return AppResult.fail("消息内容不能超过 " + MAX_CHAT_TEXT + " 字");
        }
        ChatQuote quote = null;
        if (quoteJson != null && !quoteJson.isBlank()) {
            try {
                quote = objectMapper.readValue(quoteJson, ChatQuote.class);
            } catch (Exception ignored) {
                return AppResult.fail("原文引用格式不正确");
            }
            if (quote != null && quote.text() != null) {
                quote = new ChatQuote(quote.documentId(), quote.start(), quote.end(),
                        quote.text().length() > MAX_QUOTE_TEXT
                                ? quote.text().substring(0, MAX_QUOTE_TEXT) : quote.text());
            }
        }
        List<MultipartFile> validFiles = new ArrayList<>();
        if (files != null) {
            for (MultipartFile file : files) {
                if (file != null && !file.isEmpty()) validFiles.add(file);
            }
        }
        if (validFiles.size() > MAX_FILE_COUNT) {
            return AppResult.fail("一次最多上传 " + MAX_FILE_COUNT + " 个附件");
        }
        long total = 0;
        for (MultipartFile file : validFiles) {
            if (file.getSize() > MAX_FILE_SIZE) {
                return AppResult.fail("单个附件不能超过 8MB");
            }
            total += file.getSize();
        }
        if (total > MAX_TOTAL_SIZE) {
            return AppResult.fail("附件总大小不能超过 24MB");
        }
        boolean hasQuote = quote != null && !isBlank(quote.text());
        if (text.isEmpty() && !hasQuote && validFiles.isEmpty()) {
            return AppResult.fail("请输入消息内容或添加引用/附件");
        }
        String messageId = UUID.randomUUID().toString();
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("""
                INSERT INTO task_chat_message
                    (message_id, task_id, sender_id, content, quote_document_id, quote_start,
                     quote_end, quote_text, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, messageId, taskId, actor.account().accountId(),
                text.isEmpty() ? null : text,
                hasQuote ? quote.documentId() : null,
                hasQuote ? quote.start() : null,
                hasQuote ? quote.end() : null,
                hasQuote ? quote.text() : null, now);
        List<ChatAttachmentView> saved = new ArrayList<>();
        for (MultipartFile file : validFiles) {
            String attachmentId = UUID.randomUUID().toString();
            String originalName = file.getOriginalFilename() == null ? "附件" : file.getOriginalFilename();
            String fileName = originalName.replace('\\', '/');
            int slash = fileName.lastIndexOf('/');
            if (slash >= 0) fileName = fileName.substring(slash + 1);
            if (fileName.isBlank()) fileName = "附件";
            if (fileName.length() > 200) fileName = fileName.substring(fileName.length() - 200);
            String contentType = isBlank(file.getContentType())
                    ? "application/octet-stream" : file.getContentType();
            byte[] bytes;
            try {
                bytes = file.getBytes();
            } catch (Exception failure) {
                throw new IllegalStateException("附件读取失败");
            }
            jdbc.update("""
                    INSERT INTO task_chat_attachment
                        (attachment_id, message_id, file_name, content_type, file_size, data, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, attachmentId, messageId, fileName, contentType, (long) bytes.length, bytes, now);
            saved.add(new ChatAttachmentView(attachmentId, fileName, contentType, bytes.length));
        }
        AnnotationTask task = taskRepository.findById(taskId).orElse(null);
        return AppResult.ok(new ChatMessageView(
                messageId, taskId, actor.account().accountId(), actor.account().name(),
                roleLabel(actor, task), text.isEmpty() ? null : text, quote, saved, now));
    }

    @Transactional(readOnly = true)
    public AttachmentData chatAttachment(String credential, String attachmentId) {
        Actor actor = actor(credential);
        if (actor == null || isBlank(attachmentId)) {
            return null;
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT a.file_name, a.content_type, a.data, m.task_id
                FROM task_chat_attachment a
                JOIN task_chat_message m ON m.message_id = a.message_id
                WHERE a.attachment_id = ?
                """, attachmentId);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> row = rows.get(0);
        String taskId = String.valueOf(row.get("task_id"));
        if (accessibleTaskId(actor, taskId) != null) {
            return null;
        }
        return new AttachmentData(
                (String) row.get("file_name"),
                (String) row.get("content_type"),
                (byte[]) row.get("data"));
    }

    private Map<String, List<ChatAttachmentView>> chatAttachments(List<String> messageIds) {
        Map<String, List<ChatAttachmentView>> map = new HashMap<>();
        if (messageIds == null || messageIds.isEmpty()) {
            return map;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(messageIds.size(), "?"));
        String sql = "SELECT attachment_id, message_id, file_name, content_type, file_size"
                + " FROM task_chat_attachment WHERE message_id IN (" + placeholders + ")"
                + " ORDER BY created_at ASC, attachment_id ASC";
        jdbc.query(sql, rs -> {
            ChatAttachmentView view = new ChatAttachmentView(
                    rs.getString("attachment_id"),
                    rs.getString("file_name"),
                    rs.getString("content_type"),
                    rs.getLong("file_size"));
            map.computeIfAbsent(rs.getString("message_id"), key -> new ArrayList<>()).add(view);
        }, messageIds.toArray());
        return map;
    }

    private String senderRole(Account sender, AnnotationTask task) {
        if (sender == null || task == null) {
            return "";
        }
        String accountId = sender.accountId();
        if (accountId.equals(task.arbiterId())) {
            return "仲裁员";
        }
        if (accountId.equals(task.effectiveFinalReviewerId())) {
            return "最终审核员";
        }
        if (task.annotatorIds() != null && task.annotatorIds().contains(accountId)) {
            return "标注员";
        }
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM expert_question WHERE task_id=? AND expert_id=?",
                Integer.class, task.taskId(), accountId);
        if (count != null && count > 0) {
            return "领域专家";
        }
        return "";
    }

    private static LocalDateTime toDateTime(Object value) {
        if (value instanceof LocalDateTime time) {
            return time;
        }
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        return null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record AttachmentData(String fileName, String contentType, byte[] data) {
    }
}
