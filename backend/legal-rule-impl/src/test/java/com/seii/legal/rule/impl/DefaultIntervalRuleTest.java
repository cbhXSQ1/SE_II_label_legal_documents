package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.rule.interval.IntervalAnnotation;
import com.seii.legal.rule.interval.IntervalBlock;
import com.seii.legal.rule.interval.IntervalCell;
import com.seii.legal.rule.interval.IntervalElement;
import com.seii.legal.rule.interval.IntervalResult;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DefaultIntervalRuleTest {

    private static final double DELTA = 1.0e-9;

    private final DefaultIntervalRule rule = new DefaultIntervalRule();

    @Test
    void differentSplitsProduceUniqueAtomicBlocks() {
        String doc = "ABCDEF";
        // A 的 P2 跨 B 的两个段
        IntervalAnnotation a = ann("a", "甲", el(0, 6, "ABCDEF", "P2"));
        IntervalAnnotation b = ann("b", "乙",
                el(0, 3, "ABC", "P1"),
                el(3, 6, "DEF", "P3"));

        IntervalResult result = rule.analyze(List.of(a, b), doc);

        assertEquals(0.0, result.agreement(), DELTA);
        assertEquals(100.0, result.difference(), DELTA);
        assertEquals(2, result.blocks().size());

        IntervalBlock first = result.blocks().get(0);
        assertEquals(0, first.start());
        assertEquals(3, first.end());
        assertEquals("ABC", first.text());
        assertEquals(2, first.cells().size());
        assertEquals("a", first.cells().get(0).annotatorId());
        assertEquals("P2", first.cells().get(0).type());
        assertEquals("P1", first.cells().get(1).type());

        IntervalBlock second = result.blocks().get(1);
        assertEquals(3, second.start());
        assertEquals(6, second.end());
        assertEquals("DEF", second.text());

        Set<String> ranges = new HashSet<>();
        for (IntervalBlock block : result.blocks()) {
            String key = block.start() + ":" + block.end();
            assertTrue(ranges.add(key), "start:end 必须唯一：" + key);
            assertEquals(doc.substring(block.start(), block.end()), block.text());
        }
    }

    @Test
    void repeatedTextUsesMonotonicCursor() {
        String doc = "甲乙甲乙";
        // A 只有文本、没有偏移，两次“甲乙”应依次推导到 0-2 与 2-4
        IntervalAnnotation a = ann("a", "甲",
                el(null, null, "甲乙", "X"),
                el(null, null, "甲乙", "X"));
        IntervalAnnotation b = ann("b", "乙",
                el(0, 2, "甲乙", "X"),
                el(2, 4, "甲乙", "X"));

        IntervalResult result = rule.analyze(List.of(a, b), doc);

        assertEquals(100.0, result.agreement(), DELTA);
        assertTrue(result.blocks().isEmpty(), "两次都命中同一处时会残留未覆盖区间");
    }

    @Test
    void sameTypeIsNotReportedWhileDifferentTypeIs() {
        String doc = "合同成立";
        IntervalAnnotation a = ann("a", "甲", el(0, 4, "合同成立", "SF"));
        IntervalAnnotation bSame = ann("b", "乙", el(0, 4, "合同成立", "SF"));

        IntervalResult same = rule.analyze(List.of(a, bSame), doc);
        assertEquals(100.0, same.agreement(), DELTA);
        assertEquals(0.0, same.difference(), DELTA);
        assertTrue(same.blocks().isEmpty());

        IntervalAnnotation bDiff = ann("b", "乙", el(0, 4, "合同成立", "GM"));
        IntervalResult diff = rule.analyze(List.of(a, bDiff), doc);
        assertEquals(0.0, diff.agreement(), DELTA);
        assertEquals(100.0, diff.difference(), DELTA);
        assertEquals(1, diff.blocks().size());
        IntervalBlock block = diff.blocks().get(0);
        assertEquals(0, block.start());
        assertEquals(4, block.end());
        assertEquals("合同成立", block.text());
        assertEquals("SF", block.cells().get(0).type());
        assertEquals("GM", block.cells().get(1).type());
        assertTrue(block.cells().get(0).covered());
        assertTrue(block.cells().get(1).covered());
    }

    @Test
    void uncoveredAnnotatorIsReportedAndWeightedByLength() {
        String doc = "0123456789";
        IntervalAnnotation a = ann("a", "甲", el(0, 10, "0123456789", "X"));
        IntervalAnnotation b = ann("b", "乙", el(0, 6, "012345", "X"));

        IntervalResult result = rule.analyze(List.of(a, b), doc);

        // [0,6) 甲覆盖 0-10、乙覆盖 0-6，切分不同；[6,10) 乙未覆盖
        assertEquals(0.0, result.agreement(), DELTA);
        assertEquals(100.0, result.difference(), DELTA);
        assertEquals(2, result.blocks().size());

        IntervalBlock boundaryDiff = result.blocks().get(0);
        assertEquals(0, boundaryDiff.start());
        assertEquals(6, boundaryDiff.end());
        assertEquals("012345", boundaryDiff.text());
        assertEquals(0, boundaryDiff.cells().get(0).elementStart());
        assertEquals(10, boundaryDiff.cells().get(0).elementEnd());
        assertEquals(0, boundaryDiff.cells().get(1).elementStart());
        assertEquals(6, boundaryDiff.cells().get(1).elementEnd());

        IntervalBlock block = result.blocks().get(1);
        assertEquals(6, block.start());
        assertEquals(10, block.end());
        assertEquals("6789", block.text());

        assertEquals(2, block.cells().size());
        IntervalCell covered = block.cells().get(0);
        assertEquals("a", covered.annotatorId());
        assertEquals("甲", covered.annotatorName());
        assertTrue(covered.covered());
        assertEquals("X", covered.type());
        assertEquals(0, covered.elementStart());
        assertEquals(10, covered.elementEnd());

        IntervalCell missing = block.cells().get(1);
        assertEquals("b", missing.annotatorId());
        assertEquals("乙", missing.annotatorName());
        assertFalse(missing.covered());
        assertNull(missing.type());
        assertNull(missing.elementStart());
        assertNull(missing.elementEnd());
    }

    @Test
    void agreementUsesPairRatioWeightedByDifferentLengths() {
        String doc = "0123456789";
        IntervalAnnotation a = ann("a", "甲", el(0, 10, "0123456789", "X"));
        IntervalAnnotation b = ann("b", "乙",
                el(0, 4, "0123", "X"),
                el(4, 10, "456789", "Y"));
        IntervalAnnotation c = ann("c", "丙", el(0, 10, "0123456789", "X"));

        IntervalResult result = rule.analyze(List.of(a, b, c), doc);

        // [0,4)：甲的 0-10 与乙的 0-4 边界不同，只有甲丙边界相同且 type 相同 => 1/3
        // [4,10)：甲丙边界/type 均相同，乙 type 不同 => 1/3
        // (4 * 1/3 + 6 * 1/3) / 10 = 1/3
        assertEquals(100.0 / 3, result.agreement(), DELTA);
        assertEquals(100.0 - 100.0 / 3, result.difference(), DELTA);
        assertEquals(2, result.blocks().size());
        assertEquals(0, result.blocks().get(0).start());
        assertEquals(4, result.blocks().get(0).end());
        assertEquals(4, result.blocks().get(1).start());
        assertEquals(10, result.blocks().get(1).end());
        assertEquals("456789", result.blocks().get(1).text());
    }

    @Test
    void sameTypeButDifferentSplitsProducesBlocks() {
        String doc = "0123456789ABCDE";
        IntervalAnnotation a = ann("a", "甲",
                el(0, 5, "01234", "X"),
                el(5, 15, "56789ABCDE", "SM"));
        IntervalAnnotation b = ann("b", "乙",
                el(0, 5, "01234", "X"),
                el(5, 10, "56789", "SM"),
                el(10, 15, "ABCDE", "SM"));

        IntervalResult result = rule.analyze(List.of(a, b), doc);

        // type 全部相同，但 [5,10) 与 [10,15) 的切分边界不同，仍必须输出
        assertEquals(2, result.blocks().size());
        assertEquals(100.0 / 3, result.agreement(), DELTA);

        IntervalBlock first = result.blocks().get(0);
        assertEquals(5, first.start());
        assertEquals(10, first.end());
        assertEquals("56789", first.text());
        assertEquals(2, first.cells().size());
        assertEquals(5, first.cells().get(0).elementStart());
        assertEquals(15, first.cells().get(0).elementEnd());
        assertEquals(5, first.cells().get(1).elementStart());
        assertEquals(10, first.cells().get(1).elementEnd());
        assertEquals("SM", first.cells().get(0).type());
        assertEquals("SM", first.cells().get(1).type());

        IntervalBlock second = result.blocks().get(1);
        assertEquals(10, second.start());
        assertEquals(15, second.end());
        assertEquals("ABCDE", second.text());
        assertEquals(5, second.cells().get(0).elementStart());
        assertEquals(15, second.cells().get(0).elementEnd());
        assertEquals(10, second.cells().get(1).elementStart());
        assertEquals(15, second.cells().get(1).elementEnd());
    }

    @Test
    void identicalBoundariesAreStillNotReported() {
        String doc = "0123456789";
        IntervalAnnotation a = ann("a", "甲",
                el(0, 5, "01234", "SM"),
                el(5, 10, "56789", "SM"));
        IntervalAnnotation b = ann("b", "乙",
                el(0, 5, "01234", "SM"),
                el(5, 10, "56789", "SM"));

        IntervalResult result = rule.analyze(List.of(a, b), doc);

        assertEquals(100.0, result.agreement(), DELTA);
        assertEquals(0.0, result.difference(), DELTA);
        assertTrue(result.blocks().isEmpty());
    }

    @Test
    void invalidOffsetsAreRepairedFromTextAndLocatableTextIsDropped() {
        String doc = "ABCDEF";
        // 偏移非法但文本可定位 => 用文本推导；"ZZZ" 在文档中不存在 => 丢弃
        IntervalAnnotation a = ann("a", "甲",
                el(9, 2, "ABC", "X"),
                el(null, null, "ZZZ", "X"),
                el(null, null, "DEF", "X"));
        IntervalAnnotation b = ann("b", "乙",
                el(0, 3, "ABC", "X"),
                el(3, 6, "DEF", "X"));

        IntervalResult result = rule.analyze(List.of(a, b), doc);

        assertEquals(100.0, result.agreement(), DELTA);
        assertEquals(0.0, result.difference(), DELTA);
        assertTrue(result.blocks().isEmpty());
    }

    @Test
    void emptyInputsReturnZeroWithoutException() {
        IntervalAnnotation a = ann("a", "甲");

        assertResult(rule.analyze(null, "合同成立"));
        assertResult(rule.analyze(List.of(), "合同成立"));
        assertResult(rule.analyze(List.of(a), "合同成立"));
        assertResult(rule.analyze(List.of(a, ann("b", "乙")), "合同成立"));
        assertResult(rule.analyze(List.of(a, ann("b", "乙")), null));
        assertResult(rule.analyze(List.of(a, ann("b", "乙")), ""));
    }

    private void assertResult(IntervalResult result) {
        assertEquals(0.0, result.agreement(), DELTA);
        assertEquals(0.0, result.difference(), DELTA);
        assertTrue(result.blocks().isEmpty());
    }

    private IntervalAnnotation ann(String id, String name, IntervalElement... elements) {
        return new IntervalAnnotation(id, name, List.of(elements));
    }

    private IntervalElement el(Integer start, Integer end, String text, String type) {
        return new IntervalElement(start, end, text, type);
    }
}
