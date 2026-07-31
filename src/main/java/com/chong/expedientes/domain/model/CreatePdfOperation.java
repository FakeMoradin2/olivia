package com.chong.expedientes.domain.model;

import java.util.List;

/**
 * Operación permitida: crear un PDF nuevo a partir de páginas de originales.
 */
public record CreatePdfOperation(
        String outputFileName,
        List<SourcePageRef> pages,
        String reason
) {
    public CreatePdfOperation {
        if (outputFileName == null || outputFileName.isBlank()) {
            throw new IllegalArgumentException("outputFileName requerido");
        }
        if (pages == null || pages.isEmpty()) {
            throw new IllegalArgumentException("pages no puede estar vacío");
        }
        pages = List.copyOf(pages);
        reason = reason == null ? "" : reason;
    }
}
