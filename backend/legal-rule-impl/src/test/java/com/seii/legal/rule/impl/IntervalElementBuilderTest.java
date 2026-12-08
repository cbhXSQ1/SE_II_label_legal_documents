package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalBlock;
import com.seii.legal.rule.interval.IntervalElement;
import com.seii.legal.rule.interval.IntervalElementBuilder;
import com.seii.legal.rule.interval.IntervalResult;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IntervalElementBuilderTest {

    private static final double DELTA = 1.0e-9;

    /** T2/D4 场景原文：[0,5) + [5,15) + [15,31) */
    private static final String DOC =
            "合同成立。被告应当支付全部货款逾期付款应承担违约责任及利息损失";

    private final DefaultIntervalRule rule = new DefaultIntervalRule();

    @Test
    void pieceTypeWinsWhenSegmentsAndPiecesDisagree() {
        // 陈（s4）：pieces 是 IS/GF/GF，segments 却是 IS/SM/SM
        List<Map<String, Object>> segments = List.of(
                row("x1", 0, 5, "合同成立。", "IS"),
                row("x2", 5, 15, "被告应当支付全部货款", "SM"),
                row("x3", 15, 31, "逾期付款应承担违约责任及利息损失", "SM"));
        List<Map<String, Object>> chenPieces = List.of(
                piece("x1", "合同成立。", "IS"),
                piece("x2", "被告应当支付全部货款", "GF"),
                piece("x3", "逾期付款应承担违约责任及利息损失", "GF"));
        // 刘（s3）：pieces 是 IS/SM/SM
        List<Map<String, Object>> liuPieces = List.of(
                piece("x1", "合同成立。", "IS"),
                piece("x2", "被告应当支付全部货款", "SM"),
                piece("x3", "逾期付款应承担违约责任及利息损失", "SM"));

        List<IntervalElement> chenElements = IntervalElementBuilder.build(segments, chenPieces, DOC);
        List<IntervalElement> liuElements = IntervalElementBuilder.build(segments, liuPieces, DOC);

        // 同 id 的 piece/segment 只算一个 element
        assertEquals(3, chenElements.size());
        assertEquals(3, liuElements.size());
        assertEquals("GF", chenElements.get(1).type());
        assertEquals(5, chenElements.get(1).start());
        assertEquals(15, chenElements.get(1).end());

        IntervalAnnotation chen = new IntervalAnnotation("s4", "陈", chenElements);
        IntervalAnnotation liu = new IntervalAnnotation("s3", "刘", liuElements);

        IntervalResult result = rule.analyze(List.of(liu, chen), DOC);

        // [0,5) 都是 IS；[5,15)、[15,31) 是 SM 与 GF
        assertEquals(2, result.blocks().size());
        IntervalBlock first = result.blocks().get(0);
        assertEquals(5, first.start());
        assertEquals(15, first.end());
        assertEquals("SM", first.cells().get(0).type());
        assertEquals("GF", first.cells().get(1).type());
        assertEquals(15, result.blocks().get(1).start());
        assertEquals("SM", result.blocks().get(1).cells().get(0).type());
        assertEquals("GF", result.blocks().get(1).cells().get(1).type());
        assertEquals(100.0 * 5 / 31, result.agreement(), DELTA);
    }

    @Test
    void pieceOwnOffsetsOverrideSegmentOffsets() {
        List<Map<String, Object>> segments = List.of(row("q1", 0, 5, "ABCDE", "SM"));
        List<Map<String, Object>> pieces = List.of(
                Map.of("id", "q1", "start", 5, "end", 10, "text", "FGHIJ", "type", "GF"));

        List<IntervalElement> elements = IntervalElementBuilder.build(segments, pieces, "ABCDEFGHIJ");

        assertEquals(1, elements.size());
        IntervalElement element = elements.get(0);
        assertEquals(5, element.start());
        assertEquals(10, element.end());
        assertEquals("GF", element.type());
    }

    @Test
    void pieceWithoutSegmentDerivesOffsetsByMonotonicCursor() {
        List<Map<String, Object>> pieces = List.of(
                Map.of("id", "p1", "text", "甲乙", "type", "X"),
                Map.of("id", "p2", "text", "甲乙", "type", "X"));

        List<IntervalElement> elements = IntervalElementBuilder.build(List.of(), pieces, "甲乙甲乙");

        assertEquals(2, elements.size());
        assertEquals(0, elements.get(0).start());
        assertEquals(2, elements.get(0).end());
        assertEquals(2, elements.get(1).start());
        assertEquals(4, elements.get(1).end());
    }

    @Test
    void segmentWithoutPieceFallsBackToSegmentType() {
        List<Map<String, Object>> segments = List.of(
                row("s1", 0, 4, "合同成立", "SM"),
                row("s2", 4, 8, "被告违约", "GF"));
        List<Map<String, Object>> pieces = List.of(piece("s1", "合同成立", "IS"));

        List<IntervalElement> elements = IntervalElementBuilder.build(segments, pieces, "合同成立被告违约");

        assertEquals(2, elements.size());
        assertEquals("IS", elements.get(0).type());
        assertEquals(0, elements.get(0).start());
        assertEquals(4, elements.get(0).end());
        assertEquals("GF", elements.get(1).type());
        assertEquals(4, elements.get(1).start());
        assertEquals(8, elements.get(1).end());
    }

    private Map<String, Object> row(String id, int start, int end, String text, String type) {
        return Map.of("id", id, "start", start, "end", end, "text", text, "type", type);
    }

    private Map<String, Object> piece(String id, String text, String type) {
        return Map.of("id", id, "text", text, "type", type);
    }
}
