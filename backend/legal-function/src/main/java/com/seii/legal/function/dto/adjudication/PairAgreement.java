package com.seii.legal.function.dto.adjudication;

/** 一对标注员的阶段一致度，按 FR-ADJ-05 单独展示。 */
public record PairAgreement(
        String annotatorAId,
        String annotatorAName,
        String annotatorBId,
        String annotatorBName,
        double agreement,
        double difference
) {
}
