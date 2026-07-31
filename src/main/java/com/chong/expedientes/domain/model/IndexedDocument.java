package com.chong.expedientes.domain.model;

import java.nio.file.Path;
import java.util.List;

/**
 * Documento importado con su texto indexable por página.
 */
public record IndexedDocument(
        String documentId,
        Path path,
        String fileName,
        long sizeBytes,
        int pageCount,
        String sha256,
        List<PageContent> pages,
        IndexStatus status
) {
    public enum IndexStatus {
        INDEXED,
        PARTIAL,
        FAILED
    }
}
