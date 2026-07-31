package com.chong.expedientes.domain.model;

import java.nio.file.Path;

/**
 * Página indexada con entidades detectadas, lista para planificar organización.
 */
public record PageFacts(
        String documentId,
        String fileName,
        Path path,
        int pageNumber,
        String text,
        PageContent.TextSource textSource,
        DetectedEntities entities
) {
    public String shortSnippet(int max) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String compact = text.replaceAll("\\s+", " ").trim();
        if (compact.length() <= max) {
            return compact;
        }
        return compact.substring(0, max) + "…";
    }
}
