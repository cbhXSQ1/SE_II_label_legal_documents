package com.seii.legal.function.dto.reference;

import java.util.List;

public record SaveGuideFaqCommand(
        String title,
        String guideVersion,
        String problem,
        String resolution,
        List<String> tags,
        String status
) {
}
