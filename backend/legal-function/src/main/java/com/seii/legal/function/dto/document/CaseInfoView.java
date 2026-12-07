package com.seii.legal.function.dto.document;

import com.seii.legal.data.entity.CaseInfo;

public record CaseInfoView(
        String caseNo,
        String court,
        String level,
        String trial,
        String date,
        String nature,
        String cause,
        String resultType,
        String caseType,
        String caseName,
        String publishDate,
        String storageNo,
        String relatedLaws,
        String judgePoints,
        String judgeGist
) {
    public CaseInfo toEntity() {
        return new CaseInfo(
                null,
                caseNo,
                court,
                level,
                trial,
                date,
                nature,
                cause,
                resultType,
                caseType,
                caseName,
                publishDate,
                storageNo,
                relatedLaws,
                judgePoints,
                judgeGist,
                false,
                false,
                null,
                null);
    }

    public static CaseInfoView from(CaseInfo info) {
        if (info == null) {
            return null;
        }
        return new CaseInfoView(
                info.caseNo(),
                info.court(),
                info.level(),
                info.trial(),
                info.date(),
                info.nature(),
                info.cause(),
                info.resultType(),
                info.caseType(),
                info.caseName(),
                info.publishDate(),
                info.storageNo(),
                info.relatedLaws(),
                info.judgePoints(),
                info.judgeGist());
    }
}
