package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.SourcePageRef;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfAssemblyServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void createPdf_buildsNewFileFromSelectedPages() throws Exception {
        Path source = tempDir.resolve("origen.pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage(PDRectangle.LETTER));
            document.addPage(new PDPage(PDRectangle.LETTER));
            document.addPage(new PDPage(PDRectangle.LETTER));
            document.save(source.toFile());
        }

        IndexedDocument indexed = new IndexedDocument(
                "doc-1",
                source,
                "origen.pdf",
                100,
                3,
                "hash",
                List.of(
                        new PageContent(1, "a", PageContent.TextSource.EMBEDDED),
                        new PageContent(2, "b", PageContent.TextSource.EMBEDDED),
                        new PageContent(3, "c", PageContent.TextSource.EMBEDDED)
                ),
                IndexedDocument.IndexStatus.INDEXED
        );

        Path outputDir = tempDir.resolve("out");
        Path created = new PdfAssemblyService().createPdf(
                new CreatePdfOperation(
                        "resultado.pdf",
                        List.of(
                                new SourcePageRef("doc-1", 1),
                                new SourcePageRef("doc-1", 3)
                        ),
                        "test"
                ),
                Map.of("doc-1", indexed),
                outputDir
        );

        assertTrue(created.toFile().exists());
        try (PDDocument result = Loader.loadPDF(created.toFile())) {
            assertEquals(2, result.getNumberOfPages());
        }
        // original intacto
        try (PDDocument original = Loader.loadPDF(source.toFile())) {
            assertEquals(3, original.getNumberOfPages());
        }
    }
}
