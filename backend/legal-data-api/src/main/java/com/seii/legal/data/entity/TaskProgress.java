package com.seii.legal.data.entity;

public record TaskProgress(
        int expectedCount,
        int submittedCount,
        int unsubmittedCount,
        int conflictCount,
        int confirmedCount
) {
}
