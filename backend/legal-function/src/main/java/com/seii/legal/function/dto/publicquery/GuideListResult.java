package com.seii.legal.function.dto.publicquery;

import java.util.List;

public record GuideListResult(
        List<GuideVersionView> versions,
        String currentVersion
) {
}
