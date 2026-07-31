package com.chong.expedientes.domain.model;

import java.nio.file.Path;
import java.util.List;

public record OrganizationResult(
        OrganizationPlan plan,
        List<Path> generatedFiles,
        List<String> warnings
) {
    public OrganizationResult {
        generatedFiles = generatedFiles == null ? List.of() : List.copyOf(generatedFiles);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}
