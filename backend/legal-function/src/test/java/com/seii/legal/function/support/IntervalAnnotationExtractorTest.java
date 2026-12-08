package com.seii.legal.function.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seii.legal.function.support.AnnotationPayloadAdapter.AnnotationContent;
import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalElement;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntervalAnnotationExtractorTest {

    private static final String DOCUMENT = "本院认为，买卖合同成立并生效。买方未支付货款，应承担付款责任。";

    private final AnnotationPayloadAdapter adapter = new AnnotationPayloadAdapter(new ObjectMapper());

    @Test
    void piecesTypeWinsAndSameIdSegmentsAreMerged() {
        String json = "{\"segments\":["
                + "{\"id\":\"P1\",\"start\":0,\"end\":5,\"type\":\"IS\"},"
                + "{\"id\":\"P2\",\"start\":5,\"end\":15,\"type\":\"SM\"},"
                + "{\"id\":\"P3\",\"start\":15,\"end\":31,\"type\":\"SM\"}],"
                + "\"pieces\":["
                + "{\"id\":\"P1\",\"type\":\"IS\",\"text\":\"本院认为，\"},"
                + "{\"id\":\"P2\",\"type\":\"GF\",\"text\":\"买卖合同成立并生效。\"},"
                + "{\"id\":\"P3\",\"type\":\"GF\",\"text\":\"买方未支付货款，应承担付款责任。\"}]}";
        AnnotationContent content = adapter.fromStorageJson(json);

        IntervalAnnotation annotation = IntervalAnnotationExtractor.extract("u4", "陈标注", content, DOCUMENT);

        List<IntervalElement> elements = annotation.elements();
        assertEquals(3, elements.size());
        assertEquals(0, elements.get(0).start());
        assertEquals(5, elements.get(0).end());
        assertEquals("IS", elements.get(0).type());
        assertEquals(5, elements.get(1).start());
        assertEquals(15, elements.get(1).end());
        // 关键口径：标签取 piece.type，不能被同 id 的 segment.type=SM 覆盖。
        assertEquals("GF", elements.get(1).type());
        assertEquals("买卖合同成立并生效。", elements.get(1).text());
        assertEquals("GF", elements.get(2).type());
    }

    @Test
    void derivesMissingOffsetsByMonotonicTextSearch() {
        String json = "{\"segments\":["
                + "{\"id\":\"P1\",\"text\":\"本院认为，\"},"
                + "{\"id\":\"P2\",\"text\":\"买卖合同成立并生效。\"},"
                + "{\"id\":\"P3\",\"text\":\"买方未支付货款，应承担付款责任。\"}]}";
        AnnotationContent content = adapter.fromStorageJson(json);

        List<IntervalElement> elements = IntervalAnnotationExtractor.extract("u3", "刘标注", content, DOCUMENT)
                .elements();

        assertEquals(3, elements.size());
        assertEquals(0, elements.get(0).start());
        assertEquals(5, elements.get(0).end());
        assertEquals(5, elements.get(1).start());
        assertEquals(15, elements.get(1).end());
        assertEquals(15, elements.get(2).start());
        assertEquals(31, elements.get(2).end());
    }

    @Test
    void fillsTextFromOffsetsWhenSegmentHasNoText() {
        String json = "{\"segments\":[{\"id\":\"S1\",\"start\":0,\"end\":5,\"type\":\"IS\"}]}";
        AnnotationContent content = adapter.fromStorageJson(json);

        List<IntervalElement> elements = IntervalAnnotationExtractor.extract("u3", "刘标注", content, DOCUMENT)
                .elements();

        assertEquals(1, elements.size());
        assertEquals("本院认为，", elements.get(0).text());
        assertEquals("IS", elements.get(0).type());
    }

    @Test
    void pieceOwnRangeIsUsedWhenNoSegmentMatches() {
        String json = "{\"pieces\":[{\"id\":\"P9\",\"start\":5,\"end\":15,\"type\":\"SM\",\"text\":\"买卖合同成立并生效。\"}]}";
        AnnotationContent content = adapter.fromStorageJson(json);

        IntervalAnnotation annotation = IntervalAnnotationExtractor.extract("u3", "刘标注", content, DOCUMENT);

        assertEquals(1, annotation.elements().size());
        assertEquals(5, annotation.elements().get(0).start());
        assertEquals(15, annotation.elements().get(0).end());
        assertTrue(annotation.elements().get(0).text().startsWith("买卖合同"));
    }

    @Test
    void segmentWithoutPieceStillBecomesElement() {
        String json = "{\"segments\":[{\"id\":\"S1\",\"start\":0,\"end\":10,\"type\":\"SM\"}]}";
        AnnotationContent content = adapter.fromStorageJson(json);

        List<IntervalElement> elements = IntervalAnnotationExtractor.extract("u3", "刘标注", content, DOCUMENT)
                .elements();

        assertEquals(1, elements.size());
        assertEquals(0, elements.get(0).start());
        assertEquals(10, elements.get(0).end());
        assertEquals("SM", elements.get(0).type());
        assertEquals(DOCUMENT.substring(0, 10), elements.get(0).text());
    }
}
