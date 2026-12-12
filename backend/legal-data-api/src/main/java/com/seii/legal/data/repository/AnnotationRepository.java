package com.seii.legal.data.repository;

import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Diagram;
import com.seii.legal.data.entity.Draft;
import com.seii.legal.data.entity.Element;
import com.seii.legal.data.entity.Relation;
import com.seii.legal.data.entity.Submission;
import java.util.List;
import java.util.Optional;

public interface AnnotationRepository {
    String saveCutVersion(CutVersion version);

    Optional<CutVersion> findCutVersion(String versionId);

    Optional<CutVersion> findCutVersion(String taskId, String documentId, String annotatorId, RoundType round);

    Optional<CutVersion> findCutVersionByRound(String roundId, String annotatorId);

    String saveElements(String cutVersionId, List<Element> elements);

    List<Element> findElements(String cutVersionId);

    List<Element> findElementsByVersion(String elementVersionId);

    Optional<String> findLatestElementVersion(String cutVersionId);

    String saveRelations(String elementVersionId, List<Relation> relations);

    List<Relation> findRelations(String elementVersionId);

    List<Relation> findRelationsByVersion(String relationVersionId);

    Optional<String> findLatestRelationVersion(String elementVersionId);

    String saveDiagram(Diagram diagram);

    Optional<Diagram> findDiagram(String diagramId);

    Optional<Diagram> findDiagramByRelationVersion(String relationVersionId);

    /** 当前轮次最新持久化图示；annotatorId 为空时取该轮最新一张。 */
    Optional<Diagram> findDiagramByRound(String roundId, String annotatorId);

    /** 指定轮次内的持久化图示；用于校验审查目标图示的归属，跨轮次/跨文书返回空。 */
    Optional<Diagram> findDiagramInRound(String diagramId, String roundId);

    /** 本轮仲裁员/专家最后提交的权威图示。 */
    Optional<Diagram> findAuthoritativeDiagram(String roundId);

    /** 裁定变化后旧权威图示失效，直到仲裁员/专家再次保存。 */
    void invalidateAuthoritativeDiagrams(String roundId);

    /** 关系版本所属的要素版本，用于从图示反查版本链。 */
    Optional<String> findElementVersionByRelationVersion(String relationVersionId);

    void saveDraft(Draft draft);

    Optional<Draft> findDraft(String taskId, String documentId, String annotatorId);

    Optional<Draft> findDraftByRound(String roundId, String annotatorId);

    void deleteDraftByRound(String roundId, String annotatorId);

    String saveSubmission(Submission submission, String requestId);

    List<Submission> findSubmissions(String taskId, String documentId, RoundType round, String annotatorId);

    List<Submission> findSubmissionsByRound(String roundId, String annotatorId);

    /** 按提交幂等键查找已有提交，避免重放时重复写版本链。 */
    Optional<Submission> findSubmissionByRequest(String annotatorId, String requestId);

    void updateSubmissionStatus(String submissionId, SubmissionStatus status, String returnReason, String auditNote);
}
