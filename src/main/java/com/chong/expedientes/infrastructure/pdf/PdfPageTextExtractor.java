package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.exception.PdfAnalysisException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Extrae el texto embebido de cada página con PDFBox.
 */
public class PdfPageTextExtractor {

    public List<PageContent> extract(Path path) {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            int pageCount = document.getNumberOfPages();
            List<PageContent> pages = new ArrayList<>(pageCount);

            PDFTextStripper stripper = new PDFTextStripper();
            for (int page = 1; page <= pageCount; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document);
                String cleaned = text == null ? "" : text.trim();
                PageContent.TextSource source = cleaned.isBlank()
                        ? PageContent.TextSource.EMPTY
                        : PageContent.TextSource.EMBEDDED;
                pages.add(new PageContent(page, cleaned, source));
            }

            return List.copyOf(pages);
        } catch (IOException exception) {
            throw new PdfAnalysisException(
                    "No fue posible extraer texto del PDF: " + path,
                    exception
            );
        }
    }
}
