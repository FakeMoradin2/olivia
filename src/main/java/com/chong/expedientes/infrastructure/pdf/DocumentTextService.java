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

/**
 * Obtiene texto por página: primero capa digital; si está vacía, intenta OCR.
 */
public class DocumentTextService {

    private static final int MIN_EMBEDDED_CHARS = 12;
    private static final float OCR_DPI = 200f;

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

    private boolean hasUsefulText(String text) {
        if (text == null) {
            return false;
        }
        String compact = text.replaceAll("\\s+", "");
        return compact.length() >= MIN_EMBEDDED_CHARS;
    }
}
