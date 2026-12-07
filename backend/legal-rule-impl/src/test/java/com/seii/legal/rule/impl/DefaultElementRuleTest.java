package com.seii.legal.rule.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.seii.legal.data.entity.Agreement;
import com.seii.legal.data.entity.Element;
import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultElementRuleTest {

    private final DefaultElementRule rule = new DefaultElementRule();

    @Test
    void classifyNonPropositionUsesKeywordPriority() {
        assertEquals("IS", rule.classifyNonProposition("本案争议焦点是合同是否成立。", "v1.2"));
        assertEquals("JD", rule.classifyNonProposition("判决如下：被告支付货款。", "v1.2"));
        assertEquals("JD", rule.classifyNonProposition("依照《民法典》第五百零九条，判决如下。", "v1.2"));
        assertEquals("JG", rule.classifyNonProposition("依照《民法典》第五百零九条规定，当事人应当履行义务。", "v1.2"));
        assertEquals("SS", rule.classifyNonProposition("综上，本院认为被告主张不能成立。", "v1.2"));
        assertEquals("AS", rule.classifyNonProposition("原告主张被告违约。", "v1.2"));
        assertEquals("Non-O", rule.classifyNonProposition("审判人员另行说明程序事项。", "v1.2"));
    }

    @Test
    void classifyPropositionDistinguishesFactsAndNorms() {
        assertEquals("SF", rule.classifyProposition("原告与被告于2024年5月1日签订买卖合同。", "v1.2"));
        assertEquals("GM", rule.classifyProposition("当事人应当按照约定全面履行自己的义务。", "v1.2"));
        assertEquals("SM", rule.classifyProposition("甲公司应当向乙公司支付货款。", "v1.2"));
        assertEquals("GF", rule.classifyProposition("通常情况下，人们普遍遵守交易习惯。", "v1.2"));
        assertEquals("GM", rule.classifyProposition("当事人不得违反法律、行政法规的强制性规定。", "v1.2"));
        assertEquals("SM", rule.classifyProposition("苹果是水果。", "v1.2"));
    }

    @Test
    void classifyPropositionSubTypeMapsGeneralAndSpecificNorms() {
        assertEquals("GM-L", rule.classifyPropositionSubType(
                "依照《民法典》第五百零九条规定，当事人应当履行义务。", "GM", "v1.2"));
        assertEquals("GM-I", rule.classifyPropositionSubType(
                "该条款应当理解为对履行期限的特别约定。", "GM", "v1.2"));
        assertEquals("GM-U", rule.classifyPropositionSubType(
                "按照当地交易习惯确定履行方式。", "GM", "v1.2"));
        assertEquals("GM-M", rule.classifyPropositionSubType(
                "民事活动应当遵循公序良俗。", "GM", "v1.2"));
        assertEquals("GM-O", rule.classifyPropositionSubType(
                "其他规范性判断需结合具体情形。", "GM", "v1.2"));
        assertEquals("SM-C", rule.classifyPropositionSubType(
                "双方合同约定由甲公司供货。", "SM", "v1.2"));
        assertEquals("SM", rule.classifyPropositionSubType("王五应当支付货款。", "SM", "v1.2"));
        assertEquals("SF", rule.classifyPropositionSubType("原告于当日付款。", "SF", "v1.2"));
    }

    @Test
    void propositionCandidateAcceptsMarkedOrPropositionTypedElement() {
        assertTrue(rule.isPropositionCandidate(element("e1", "甲", "SF", "", 1, 0, 1, false)));
        assertTrue(rule.isPropositionCandidate(element("e2", "乙", "", "", 2, 0, 1, true)));
        assertFalse(rule.isPropositionCandidate(element("e3", "丙", "Non-O", "", 3, 0, 1, false)));
        assertFalse(rule.isPropositionCandidate(null));
    }

    @Test
    void findUnassignedReturnsElementsWithoutType() {
        Element assigned = element("e1", "甲", "SF", "", 1, 0, 1, false);
        Element missing = element("e2", "乙", null, "", 2, 0, 1, false);
        Element invalid = element("e3", "丙", "XYZ", "", 3, 0, 1, false);
        Element nonProposition = element("e4", "丁", "Non-O", "", 4, 0, 1, false);
        assertEquals(List.of("e2", "e3"), rule.findUnassigned(List.of(assigned, missing, invalid, nonProposition)));
    }

    @Test
    void compareElementsUsesBoundaryAndLabel() {
        Element leftOne = element("a1", "甲", "SF", "", 1, 0, 2, true);
        Element leftTwo = element("a2", "乙", "SM", "", 2, 3, 5, true);
        Element rightOne = element("b1", "甲", "SF", "", 1, 0, 2, true);
        Element rightTwo = element("b2", "乙", "SM", "", 2, 3, 5, true);
        Agreement same = rule.compareElements(List.of(leftOne, leftTwo), List.of(rightOne, rightTwo));
        assertEquals(1.0, same.agreement(), 1.0e-9);
        assertEquals(0.0, same.difference(), 1.0e-9);
        Element changed = element("b3", "乙", "GM", "", 2, 3, 5, true);
        Agreement different = rule.compareElements(List.of(leftOne, leftTwo), List.of(rightOne, changed));
        assertEquals(0.5, different.agreement(), 1.0e-9);
        assertEquals(1, different.items().stream().filter(item -> "标签选择".equals(item.type())).count());
    }

    private Element element(String id, String paragraph, String type, String subtype, int sequence,
                            int start, int end, boolean proposition) {
        return new Element(id, "cut", "version", paragraph, type, subtype, sequence,
                start, end, proposition, "", paragraph);
    }
}
