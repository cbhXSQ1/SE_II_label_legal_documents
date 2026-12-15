package com.seii.legal.data.entity;

public record Element(
        String elementId,
        String cutVersionId,
        String versionId,
        String paragraph,
        String typeCode,
        String subtype,
        int sequence,
        int startOffset,
        int endOffset,
        boolean proposition,
        String difficultQuestion,
        String content,
        String reason
) {
    public Element(String elementId, String cutVersionId, String versionId, String paragraph,
            String typeCode, String subtype, int sequence, int startOffset, int endOffset,
            boolean proposition, String difficultQuestion, String content) {
        this(elementId, cutVersionId, versionId, paragraph, typeCode, subtype, sequence,
                startOffset, endOffset, proposition, difficultQuestion, content, null);
    }
}
