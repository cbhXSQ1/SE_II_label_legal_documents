package com.seii.legal.data.repository;

import com.seii.legal.common.page.PageResult;
import com.seii.legal.data.entity.AnswerItem;
import com.seii.legal.data.entity.AnswerRecord;
import com.seii.legal.data.entity.AnswerTiming;
import com.seii.legal.data.entity.DifferenceItem;
import com.seii.legal.data.entity.Exercise;
import com.seii.legal.data.entity.KnowledgePoint;
import com.seii.legal.data.entity.LearningMaterial;
import com.seii.legal.data.entity.LearningRecord;
import com.seii.legal.data.entity.LearningStat;
import com.seii.legal.data.entity.PointScoreRow;
import com.seii.legal.data.entity.Question;
import com.seii.legal.data.entity.TeacherFeedback;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TeachingRepository {
    String saveKnowledgePoint(KnowledgePoint point);

    Optional<KnowledgePoint> findKnowledgePoint(String pointId);

    void deleteKnowledgePoint(String pointId);

    PageResult<KnowledgePoint> findKnowledgePoints(String teacherId, String category, int page, int size);

    String saveMaterial(LearningMaterial material);

    Optional<LearningMaterial> findMaterial(String materialId);

    /** 按附件文件反查学习材料；默认实现兼容测试替身。 */
    default List<LearningMaterial> findMaterialsByFileId(String fileId) {
        return List.of();
    }

    void updateMaterialStatus(String materialId, String status, String operatorId, LocalDateTime time);

    PageResult<LearningMaterial> findMaterials(String classId, String status, int page, int size);

    void saveLearningRecord(LearningRecord record);

    /**
     * 原子累加学习时长并设置上限，避免并发上报丢失与客户端无限刷时长。
     * 默认实现退回整条覆盖，兼容测试替身。
     */
    default void addLearningDuration(String studentId, String materialId, int seconds, LocalDateTime readAt) {
        saveLearningRecord(new LearningRecord(studentId, materialId, readAt, seconds, readAt));
    }

    Optional<LearningRecord> findLearningRecord(String studentId, String materialId);

    String saveQuestion(Question question);

    Optional<Question> findQuestion(String questionId);

    /** 按题目 id + 版本读取内容，用于历史作答按当时标准评分。 */
    Optional<Question> findQuestionVersion(String questionId, int version);

    /** 读取练习绑定的题目版本内容；题库移除不影响已有练习。 */
    default List<Question> findExerciseQuestions(String exerciseId) {
        return findExercise(exerciseId)
                .map(exercise -> exercise.questionIds() == null ? List.<Question>of()
                        : exercise.questionIds().stream()
                                .map(this::findQuestion)
                                .filter(Optional::isPresent)
                                .map(Optional::get)
                                .toList())
                .orElse(List.of());
    }

    /** 把题目从教师题库移除：只改题库状态，不动已有练习引用。 */
    default int removeQuestionFromBank(String questionId, String teacherId, LocalDateTime time) {
        return 0;
    }

    /** 题库、练习、历史作答都不再引用时，物理清理题目及版本。 */
    default boolean purgeQuestionIfUnreferenced(String questionId) {
        return false;
    }

    default boolean hasExerciseReference(String questionId, int version) {
        return false;
    }

    default boolean hasAnswerReference(String questionId, int version) {
        return false;
    }

    PageResult<Question> findQuestions(String classId, String pointId, int page, int size);

    String saveExercise(Exercise exercise);

    Optional<Exercise> findExercise(String exerciseId);

    void updateExerciseStatus(String exerciseId, String status, String operatorId, LocalDateTime time);

    void updateExerciseAnswersPublished(String exerciseId, boolean published, String operatorId,
            LocalDateTime time);

    PageResult<Exercise> findExercises(String classId, String status, int page, int size);

    String saveAnswer(AnswerRecord answer, String requestId);

    void saveAnswerDraft(AnswerRecord draft);

    Optional<AnswerRecord> findAnswerDraft(String studentId, String exerciseId);

    void deleteAnswerDraft(String studentId, String exerciseId);

    Optional<AnswerRecord> findAnswer(String answerId);

    /** 按客户端提交标识查找已落库的作答，用于幂等重放。 */
    default Optional<AnswerRecord> findAnswerByRequest(String studentId, String requestId) {
        return Optional.empty();
    }

    List<AnswerRecord> findAnswers(String studentId, String exerciseId);

    void saveAnswerItems(String answerId, List<AnswerItem> items);

    List<AnswerItem> findAnswerItems(String answerId);

    List<PointScoreRow> findPointScoreRows(String studentId, String classId, String exerciseId,
            LocalDateTime from, LocalDateTime to);

    void saveAnswerTiming(AnswerTiming timing);

    Optional<AnswerTiming> findAnswerTiming(String answerId);

    void updateAnswerStatus(String answerId, String status, String feedback, String teacherId, LocalDateTime time);

    void updateAnswerScore(String answerId, double score);

    /** 教师逐题录入/确认得分时同步题目明细，避免总分与逐题分口径不一致。 */
    void updateAnswerItemScore(String answerId, String questionId, double score);

    void saveDifference(String answerId, List<DifferenceItem> items);

    List<DifferenceItem> findDifferences(String answerId, String questionId);

    void saveTeacherFeedback(String answerId, String teacherId, String content, LocalDateTime time);

    Optional<TeacherFeedback> findTeacherFeedback(String answerId);

    LearningStat findLearningStat(String studentId, String classId, String pointId, String exerciseId, LocalDateTime from, LocalDateTime to);

    void saveWeakThreshold(String classId, int threshold);

    Optional<Integer> findWeakThreshold(String classId);
}
