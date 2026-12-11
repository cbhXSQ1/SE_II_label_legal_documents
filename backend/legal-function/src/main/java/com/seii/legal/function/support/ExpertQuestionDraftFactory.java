package com.seii.legal.function.support;

import com.seii.legal.common.enums.QuestionStatus;
import com.seii.legal.data.entity.AnnotationTask;
import com.seii.legal.data.entity.Document;
import com.seii.legal.data.entity.ExpertQuestion;
import com.seii.legal.data.entity.TaskRound;
import com.seii.legal.data.repository.DocumentRepository;
import com.seii.legal.function.dto.adjudication.ExpertQuestionCommand;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 专家问题草稿工厂：把命令、当前轮次和文档快照合并成一条可独立还原现场的问题记录。
 *
 * <p>documentId 优先使用命令中的值（多文书任务），其次复用同冲突的历史问题，
 * 最后才回退到任务首篇文书，避免多文书任务把问题挂到错误的文书上。</p>
 */
@Component
public class ExpertQuestionDraftFactory {

    private final DocumentRepository documentRepository;

    public ExpertQuestionDraftFactory(DocumentRepository documentRepository) {
        this.documentRepository = documentRepository;
    }

    public String resolveDocumentId(AnnotationTask task, ExpertQuestionCommand command) {
        List<String> documentIds = task == null || task.documentIds() == null
                ? List.of() : task.documentIds().stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();
        String requested = command == null ? null : command.documentId();
        if (requested != null && !requested.isBlank() && documentIds.contains(requested)) {
            return requested;
        }
        if (documentIds.size() == 1) {
            return documentIds.get(0);
        }
        // 多文书任务没有明确文书时，仍给出可用的首篇文书，避免旧客户端直接失败；
        // 前端会在命令里带上 documentId，新链路不会再挂错文书。
        return documentIds.isEmpty() ? null : documentIds.get(0);
    }

    public ExpertQuestion build(
            AnnotationTask task, String documentId, TaskRound round, ExpertQuestionCommand command) {
        Document document = documentId == null ? null
                : documentRepository.findById(documentId).orElse(null);
        int[] range = rangeOf(command);
        String text = conflictText(command, document, range);
        return new ExpertQuestion(
                null,
                task.taskId(),
                documentId,
                command.conflictId(),
                command.expertId(),
                questionContent(command),
                QuestionStatus.PENDING,
                LocalDateTime.now(),
                null,
                round == null ? null : round.roundId(),
                range == null ? null : range[0],
                range == null ? null : range[1],
                text,
                task.name(),
                document == null ? null : document.title(),
                command.guideClause());
    }

    private static int[] rangeOf(ExpertQuestionCommand command) {
        if (command.conflictStart() != null && command.conflictEnd() != null
                && command.conflictEnd() > command.conflictStart()) {
            return new int[]{command.conflictStart(), command.conflictEnd()};
        }
        return ExpertQuestionReadModel.parseRange(command.conflictId());
    }

    private static String conflictText(ExpertQuestionCommand command, Document document, int[] range) {
        if (command.conflictText() != null && !command.conflictText().isBlank()) {
            return command.conflictText();
        }
        if (document == null || document.content() == null || range == null) {
            return null;
        }
        String content = document.content();
        if (range[0] < 0 || range[1] > content.length() || range[1] <= range[0]) {
            return null;
        }
        return content.substring(range[0], range[1]);
    }

    private static String questionContent(ExpertQuestionCommand command) {
        List<String> parts = new ArrayList<>();
        if (command.guideClause() != null && !command.guideClause().isBlank()) {
            parts.add("指南条款：" + command.guideClause());
        }
        if (command.conflictLabel() != null && !command.conflictLabel().isBlank()) {
            parts.add("冲突标签：" + command.conflictLabel());
        }
        if (command.annotatorResults() != null && !command.annotatorResults().isBlank()) {
            parts.add("标注结果：" + command.annotatorResults());
        }
        if (command.note() != null && !command.note().isBlank()) {
            parts.add(command.note());
        }
        return String.join("\n", parts);
    }
}
