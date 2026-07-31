package com.chong.expedientes.domain.model;

import java.nio.file.Path;

/**
 * Coincidencia de búsqueda: documento + página + fragmento de contexto.
 */
public record SearchHit(
        String documentId,
        String fileName,
        Path path,
        int pageNumber,
        String snippet
) {
}
