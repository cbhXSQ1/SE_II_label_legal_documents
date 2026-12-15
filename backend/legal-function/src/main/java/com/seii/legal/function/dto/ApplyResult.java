package com.seii.legal.function.dto;

public record ApplyResult(String applicationId, String approverRole, String approverHint) {
    public ApplyResult(String applicationId) {
        this(applicationId, null, null);
    }
}
