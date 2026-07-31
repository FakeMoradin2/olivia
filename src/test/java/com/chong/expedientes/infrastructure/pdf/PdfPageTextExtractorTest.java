package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.domain.model.PageContent;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfPageTextExtractorTest {

    @TempDir
    Path tempDir;

    @Test
    void extract_returnsTextPerPage() throws IOException {
        Path pdf = tempDir.resolve("texto.pdf");
        try (PDDocument document = new PDDocument()) {
            addTextPage(document, "Pagina uno del expediente");
            addTextPage(document, "Pagina dos con folio 123");
            document.save(pdf.toFile());
        }

        List<PageContent> pages = new PdfPageTextExtractor().extract(pdf);

        assertEquals(2, pages.size());
        assertEquals(1, pages.get(0).pageNumber());
        assertTrue(pages.get(0).text().contains("Pagina uno"));
        assertEquals(PageContent.TextSource.EMBEDDED, pages.get(0).source());
        assertTrue(pages.get(1).text().contains("folio 123"));
    }

    private static void addTextPage(PDDocument document, String text) throws IOException {
        PDPage page = new PDPage(PDRectangle.LETTER);
        document.addPage(page);
        try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
            stream.beginText();
            stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            stream.newLineAtOffset(50, 700);
            stream.showText(text);
            stream.endText();
        }
    }
}
