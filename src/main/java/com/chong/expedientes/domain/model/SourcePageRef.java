package com.chong.expedientes.domain.model;

/**
 * Referencia a una página de un PDF original (1-based).
 */
public record SourcePageRef(
        String documentId,
        int pageNumber
) {
    public SourcePageRef {
        if (documentId == null || documentId.isBlank()) {
            throw new IllegalArgumentException("documentId requerido");
        }
        if (pageNumber < 1) {
            throw new IllegalArgumentException("pageNumber debe ser >= 1");
        }
    }
}
