package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.domain.model.PdfInfo;
import com.chong.expedientes.exception.PdfAnalysisException;
import com.chong.expedientes.infrastructure.pdf.filysystem.FileHashCalculator;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfAnalyzerServiceTest {

    @TempDir
    Path tempDir;

    private PdfAnalyzerService analyzer;

    @BeforeEach
    void setUp() {
        analyzer = new PdfAnalyzerService(
                new PdfFileValidator(),
                new FileHashCalculator()
        );
    }

    @Test
    void analyze_whenPathIsNull_throwsPdfAnalysisException() {
        assertThrows(PdfAnalysisException.class, () -> analyzer.analyze(null));
    }

    @Test
    void analyze_whenFileIsNotPdf_throwsPdfAnalysisException() throws IOException {
        Path textFile = Files.writeString(tempDir.resolve("nota.txt"), "hola");
        assertThrows(PdfAnalysisException.class, () -> analyzer.analyze(textFile));
    }

    @Test
    void analyze_whenFileLooksLikePdfButIsCorrupt_throwsPdfAnalysisException()
            throws IOException {
        Path fakePdf = Files.writeString(
                tempDir.resolve("falso.pdf"),
                "%PDF-1.4\ncontenido inválido",
                StandardCharsets.ISO_8859_1
        );
        assertThrows(PdfAnalysisException.class, () -> analyzer.analyze(fakePdf));
    }

    @Test
    void analyze_whenPdfIsValid_returnsPdfInfo() throws IOException {
        Path pdf = createPdf(tempDir.resolve("expedientes.pdf"), 3);

        PdfInfo info = analyzer.analyze(pdf);

        assertEquals("expedientes.pdf", info.fileName());
        assertEquals(3, info.pageCount());
        assertTrue(info.sizeBytes() > 0);
        assertEquals(64, info.sha256().length());
        assertEquals(pdf.toAbsolutePath().normalize(), info.path().toAbsolutePath().normalize());
    }

    @Test
    void analyze_whenCalledTwice_returnsSameHash() throws IOException {
        Path pdf = createPdf(tempDir.resolve("mismo.pdf"), 2);

        PdfInfo first = analyzer.analyze(pdf);
        PdfInfo second = analyzer.analyze(pdf);

        assertEquals(first.sha256(), second.sha256());
    }

    private static Path createPdf(Path path, int pages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                document.addPage(new PDPage(PDRectangle.LETTER));
            }
            document.save(path.toFile());
        }
        return path;
    }
}
