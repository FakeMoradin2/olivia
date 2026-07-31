package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.infrastructure.ocr.OcrEngine;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Obtiene texto por página: capa digital primero; OCR si está vacía o es basura.
 * Procesa página a página para no cargar todo en RAM de golpe.
 */
public class DocumentTextService {

    private static final int MIN_EMBEDDED_CHARS = 18;
    private static final float OCR_DPI = 300f;
    private static final Pattern LETTERS = Pattern.compile("[\\p{L}\\p{N}]");

    private final PdfPageTextExtractor textExtractor;
    private final OcrEngine ocrEngine;

    public DocumentTextService(PdfPageTextExtractor textExtractor, OcrEngine ocrEngine) {
        this.textExtractor = textExtractor;
        this.ocrEngine = ocrEngine;
    }

    public List<PageContent> extractPages(Path path) {
        List<PageContent> embedded = textExtractor.extract(path);
        if (!needsOcr(embedded) || !ocrEngine.isAvailable()) {
            return embedded;
        }

        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            PDFRenderer renderer = new PDFRenderer(document);
            List<PageContent> enriched = new ArrayList<>(embedded.size());

            for (PageContent page : embedded) {
                if (hasUsefulText(page.text())) {
                    enriched.add(page);
                    continue;
                }

                BufferedImage image = renderer.renderImageWithDPI(
                        page.pageNumber() - 1,
                        OCR_DPI,
                        ImageType.RGB
                );
                String ocrText = ocrEngine.recognize(image);
                if (ocrText == null || ocrText.isBlank()) {
                    enriched.add(page);
                } else {
                    enriched.add(new PageContent(
                            page.pageNumber(),
                            ocrText.trim(),
                            PageContent.TextSource.OCR
                    ));
                }
            }

            return List.copyOf(enriched);
        } catch (IOException exception) {
            return embedded;
        }
    }

    private boolean needsOcr(List<PageContent> pages) {
        return pages.stream().anyMatch(page -> !hasUsefulText(page.text()));
    }

    /**
     * Texto útil = suficiente contenido alfanumérico (evita páginas con solo espacios/ruido).
     */
    boolean hasUsefulText(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        long alphaNum = LETTERS.matcher(text).results().count();
        if (alphaNum < MIN_EMBEDDED_CHARS) {
            return false;
        }
        // Si casi no hay letras frente a símbolos, probablemente es basura de extracción.
        double ratio = (double) alphaNum / Math.max(1, text.replaceAll("\\s+", "").length());
        return ratio >= 0.35;
    }
}
