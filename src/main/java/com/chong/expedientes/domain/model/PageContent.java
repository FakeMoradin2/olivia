package com.chong.expedientes.domain.model;

/**
 * Texto extraído de una página de un PDF.
 *
 * @param pageNumber número de página (1-based)
 * @param text       texto crudo de la página
 * @param source     origen del texto (capa digital u OCR)
 */
public record PageContent(
        int pageNumber,
        String text,
        TextSource source
) {
    public enum TextSource {
        EMBEDDED,
        OCR,
        EMPTY
    }
}
