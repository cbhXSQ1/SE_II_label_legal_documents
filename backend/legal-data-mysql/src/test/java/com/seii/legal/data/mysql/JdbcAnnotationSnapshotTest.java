package com.seii.legal.data.mysql;

import com.fasterxml.jackson.core.type.TypeReference;
import com.seii.legal.data.entity.Element;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdbcAnnotationSnapshotTest {

    @Test
    void snapshotElementsPreservesReasonDifficultQuestionAndAllFields() {
        Element source = new Element(
                "e1", "old-cut", "old-version", "P1", "SF", "单称", 3,
                1, 5, true, "疑难说明", "甲乙丙丁", "裁判理由");

        List<Element> snapshot = JdbcAnnotationRepository.snapshotElements(
                "cut-1", "ver-1", List.of(source));

        assertEquals(1, snapshot.size());
        Element saved = snapshot.get(0);
        assertEquals("e1", saved.elementId());
        assertEquals("cut-1", saved.cutVersionId());
        assertEquals("ver-1", saved.versionId());
        assertEquals("P1", saved.paragraph());
        assertEquals("SF", saved.typeCode());
        assertEquals("单称", saved.subtype());
        assertEquals(3, saved.sequence());
        assertEquals(1, saved.startOffset());
        assertEquals(5, saved.endOffset());
        assertTrue(saved.proposition());
        assertEquals("疑难说明", saved.difficultQuestion());
        assertEquals("甲乙丙丁", saved.content());
        assertEquals("裁判理由", saved.reason());

        List<Element> decoded = JsonLists.decode(
                JsonLists.encode(snapshot), new TypeReference<List<Element>>() {});
        assertEquals("裁判理由", decoded.get(0).reason());
        assertEquals("疑难说明", decoded.get(0).difficultQuestion());
        assertEquals("SF", decoded.get(0).typeCode());
    }

    @Test
    void snapshotElementsGeneratesMissingIdentityWithoutDroppingFields() {
        Element source = new Element(
                null, null, null, null, "GF", "", 1,
                0, 2, false, "", "甲乙", "理由");

        Element saved = JdbcAnnotationRepository.snapshotElements(
                "cut-2", "ver-2", List.of(source)).get(0);

        assertNotNull(saved.elementId());
        assertFalse(saved.elementId().isBlank());
        assertEquals("理由", saved.reason());
        assertEquals("GF", saved.typeCode());
        assertEquals("甲乙", saved.content());
    }
}
