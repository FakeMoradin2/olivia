package com.chong.expedientes.domain.model;

import java.util.List;

/**
 * Plan estructurado generado por heurística o IA local.
 * Java valida y ejecuta; la IA no ejecuta nada directamente.
 */
public record OrganizationPlan(
        String instruction,
        String summary,
        String generatedBy,
        List<CreatePdfOperation> operations
) {
    public OrganizationPlan {
        if (instruction == null) {
            instruction = "";
        }
        if (summary == null) {
            summary = "";
        }
        if (generatedBy == null) {
            generatedBy = "unknown";
        }
        operations = operations == null ? List.of() : List.copyOf(operations);
    }

    public boolean isEmpty() {
        return operations.isEmpty();
    }
}
