package com.seii.legal.function.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.common.enums.RoundType;
import com.seii.legal.common.enums.SubmissionStatus;
import com.seii.legal.data.entity.AdjudicationRecord;
import com.seii.legal.data.entity.CutVersion;
import com.seii.legal.data.entity.Submission;
import com.seii.legal.function.support.AnnotationPayloadAdapter.AnnotationContent;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FinalAnnotationComposerTest {

    private final AnnotationPayloadAdapter adapter = new AnnotationPayloadAdapter(new ObjectMapper());

    @Test
    void mixesElementDecisionsAndKeepsRelationStageCoherent() {
        String text = "甲甲甲甲甲乙乙乙乙乙";
        CutVersion cut = new CutVersion("cut-1", "t1", "d1", null, RoundType.STRUCTURED,
                "r1", List.of("5"), List.of("P1", "P2"), LocalDateTime.now());
        Submission a = submission("a", "SM", "GF", "R-A", "S(P1, P2)");
        Submission b = submission("b", "SF", "SM", "R-B", "A(P1, P2)");
        List<AdjudicationRecord> decisions = List.of(
                decision("i-0-5", "ELEMENT", 0, 5, "b", "SF"),
                decision("i-5-10", "ELEMENT", 5, 10, "a", "GF"),
                decision("r-0-10-x", "RELATION", 0, 10, "b", "A(P1, P2)"));

        FinalAnnotationComposer.Result result = new FinalAnnotationComposer(adapter)
                .compose(cut, text, List.of(a, b), decisions);

        assertNotNull(result);
        assertEquals("SF", result.snapshot().elements().get(0).typeCode());
        assertEquals("GF", result.snapshot().elements().get(1).typeCode());
        assertEquals(1, result.snapshot().relations().size());
        assertEquals("A(P1, P2)", result.snapshot().relations().get(0).formalExpression());
        // 图示由最终要素/关系生成：2 个命题节点 + 1 个关系节点。
        assertEquals(3, result.snapshot().diagram().nodes().size());
        org.junit.jupiter.api.Assertions.assertFalse(result.snapshot().diagram().edges().isEmpty());
    }

    private Submission submission(String annotatorId, String firstType, String secondType,
                                  String relationId, String expression) {
        AnnotationContent content = new AnnotationContent(
                List.of(),
                List.of(
                        Map.of("id", "P1", "text", "甲甲甲甲甲", "start", 0, "end", 5,
                                "type", firstType, "subtype", ""),
                        Map.of("id", "P2", "text", "乙乙乙乙乙", "start", 5, "end", 10,
                                "type", secondType, "subtype", "")),
                List.of(Map.of("id", relationId, "type", "S", "members", List.of("P1", "P2"),
                        "formal", expression)),
                List.of());
        return new Submission(null, "t1", "d1", RoundType.STRUCTURED, "r1", annotatorId,
                LocalDateTime.now(), "v1", adapter.toStorageJson(content, null),
                SubmissionStatus.SUBMITTED, null);
    }

    private AdjudicationRecord decision(String conflictId, String kind, int start, int end,
                                        String annotatorId, String payload) {
        return new AdjudicationRecord(null, "t1", "d1", RoundType.STRUCTURED, "r1",
                conflictId, kind, start + ":" + end, payload, "", "选择", payload, "arb",
                LocalDateTime.now(), null, null, null, "理由", null, kind, start, end,
                annotatorId, payload);
    }
}
