package com.seii.legal.data.repository;

import com.seii.legal.common.enums.QuestionStatus;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.VersionType;
import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.DiagramReview;
import com.seii.legal.data.entity.ExpertQuestion;
import com.seii.legal.data.entity.ExpertReply;
import com.seii.legal.data.entity.FinalVersion;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface AdjudicationRepository {
    String saveDecision(AdjudicationRecord record);

    /** 更新既有裁定：用于“提交专家”挂起后，专家回复或仲裁员重新裁定同一冲突。 */
    void updateDecision(AdjudicationRecord record);

    List<AdjudicationRecord> findDecisions(String taskId, String documentId, RoundType round);

    List<AdjudicationRecord> findDecisionsByRound(String roundId);

    /** 裁定前退回某轮提交时清空该轮已保存的裁定（含专家挂起记录）。 */
    void deleteDecisionsByRound(String roundId);

    String saveExpertQuestion(ExpertQuestion question);

    Optional<ExpertQuestion> findExpertQuestion(String questionId);

    PageResult<ExpertQuestion> findExpertQuestions(String expertId, QuestionStatus status, int page, int size);

    /** 仲裁员按任务查看本任务的全部专家问题（含已回复），status 为空表示全部状态。 */
    List<ExpertQuestion> findExpertQuestionsByTask(String taskId, QuestionStatus status);

    /** 同一任务同一冲突的待回复问题（历史数据缺少 round_id 时的兼容查询）。 */
    Optional<ExpertQuestion> findPendingExpertQuestion(String taskId, String conflictId);

    /** 同一轮次同一冲突的待回复问题，用于重复“提交专家”时保持幂等。 */
    Optional<ExpertQuestion> findPendingExpertQuestionByRound(String roundId, String conflictId);

    /** 某一轮次的全部专家问题，用于给冲突行补 expertStatus。 */
    List<ExpertQuestion> findExpertQuestionsByRound(String roundId);

    String saveExpertReply(ExpertReply reply);

    Optional<ExpertReply> findLatestExpertReply(String questionId);

    /** 按回复编号读取，用于裁定前校验 expertReplyId 的归属。 */
    Optional<ExpertReply> findExpertReply(String replyId);

    void updateQuestionStatus(String questionId, QuestionStatus status);

    List<DiagramReview> findDiagramReviews(String taskId, String documentId);

    void saveDiagramReview(DiagramReview review);

    /** 删除任务/文书下全部图示审查记录（含历史无轮次记录），退回上游时使审查失效。 */
    default void deleteDiagramReviews(String taskId, String documentId) {
    }

    String saveFinalVersion(FinalVersion version);

    /** 删除任务/文书下指定类型的最终版本记录，退回或重新确认前清理旧产物。 */
    default void deleteFinalVersions(String taskId, String documentId, VersionType versionType) {
    }

    Optional<FinalVersion> findFinalVersion(String taskId, String documentId);

    Optional<FinalVersion> findFinalVersion(String taskId, String documentId, VersionType versionType);

    Optional<FinalVersion> findFinalVersionByRound(String roundId, VersionType versionType);

    void confirmTask(String taskId, String confirmerId, LocalDateTime time);
}
