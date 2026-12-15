package com.seii.legal.function.dto.adjudication;

import com.seii.legal.common.enums.QuestionStatus;
import java.time.LocalDateTime;

/**
 * 涓撳闂璇绘ā鍨嬨€?
 *
 * <p>淇濈暀闂鏈韩鐨勫畾浣嶅瓧娈碉紝鍚屾椂鎻愪緵浠诲姟鍚嶃€佹枃涔︽爣棰樸€佸師鏂囧尯闂淬€佸師鏂囥€佹寚鍗楁潯娆?
 * 涓庣姸鎬佹枃妗堬紝浣夸笓瀹舵敹浠剁鍜屼徊瑁佸憳浠诲姟瑙嗗浘鏃犻渶鍐嶅洖鏌ユ彁闂幇鍦恒€?/p>
 */
public record ExpertQuestionView(
        String questionId,
        String taskId,
        String documentId,
        String conflictId,
        String expertId,
        String content,
        QuestionStatus status,
        LocalDateTime askedAt,
        LocalDateTime repliedAt,
        String id,
        String conflictLabel,
        String guideClause,
        String annotatorResults,
        String replyContent,
        String replyId,
        String taskName,
        String documentTitle,
        Integer start,
        Integer end,
        String conflictText,
        String statusLabel,
        String diagramJson,
        String documentText
) {
    /** 鍏煎鏃х殑涔濆瓧娈佃皟鐢ㄣ€?*/
    public ExpertQuestionView(
            String questionId,
            String taskId,
            String documentId,
            String conflictId,
            String expertId,
            String content,
            QuestionStatus status,
            LocalDateTime askedAt,
            LocalDateTime repliedAt) {
        this(questionId, taskId, documentId, conflictId, expertId, content, status,
                askedAt, repliedAt, questionId, null, null, null, null, null,
                null, null, null, null, null, null, null, null);
    }

    /** 鍏煎鍔犲叆鍐茬獊鏍囩/鎸囧崡鏉℃绛夊瓧娈靛悗鐨勫崄涓夊瓧娈佃皟鐢ㄣ€?*/
    public ExpertQuestionView(
            String questionId,
            String taskId,
            String documentId,
            String conflictId,
            String expertId,
            String content,
            QuestionStatus status,
            LocalDateTime askedAt,
            LocalDateTime repliedAt,
            String id,
            String conflictLabel,
            String guideClause,
            String annotatorResults) {
        this(questionId, taskId, documentId, conflictId, expertId, content, status,
                askedAt, repliedAt, id, conflictLabel, guideClause, annotatorResults, null, null,
                null, null, null, null, null, null, null, null);
    }

    /** 鍏煎鏈惡甯?replyId 鐨勫崄鍥涘瓧娈佃皟鐢ㄣ€?*/
    public ExpertQuestionView(
            String questionId,
            String taskId,
            String documentId,
            String conflictId,
            String expertId,
            String content,
            QuestionStatus status,
            LocalDateTime askedAt,
            LocalDateTime repliedAt,
            String id,
            String conflictLabel,
            String guideClause,
            String annotatorResults,
            String replyContent) {
        this(questionId, taskId, documentId, conflictId, expertId, content, status,
                askedAt, repliedAt, id, conflictLabel, guideClause, annotatorResults, replyContent, null,
                null, null, null, null, null, null, null, null);
    }

    /** 鍏煎鍙ˉ鍏?replyId 鐨勫崄浜斿瓧娈佃皟鐢紙K2 涔嬪悗鐨勮皟鐢ㄧ偣锛夈€?*/
    public ExpertQuestionView(
            String questionId,
            String taskId,
            String documentId,
            String conflictId,
            String expertId,
            String content,
            QuestionStatus status,
            LocalDateTime askedAt,
            LocalDateTime repliedAt,
            String id,
            String conflictLabel,
            String guideClause,
            String annotatorResults,
            String replyContent,
            String replyId) {
        this(questionId, taskId, documentId, conflictId, expertId, content, status,
                askedAt, repliedAt, id, conflictLabel, guideClause, annotatorResults, replyContent, replyId,
                null, null, null, null, null, null, null, null);
    }
}
