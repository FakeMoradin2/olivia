package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.exception.PdfAnalysisException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PdfFileValidatorTest {

    private final PdfFileValidator validator = new PdfFileValidator();

    @TempDir
    Path tempDir;

    @Test
    void validate_whenPathIsNull_throwsPdfAnalysisException() {
        PdfAnalysisException exception = assertThrows(
                PdfAnalysisException.class,
                () -> validator.validate(null)
        );

        assertEquals(
                "La ruta del archivo no puede ser nula",
                exception.getMessage()
        );
    }

    @Test
    void validate_whenFileDoesNotExist_throwsPdfAnalysisException() {
        Path nonexistentFile = tempDir.resolve("inexistente.pdf");

        PdfAnalysisException exception = assertThrows(
                PdfAnalysisException.class,
                () -> validator.validate(nonexistentFile)
        );

        assertEquals(
                "El archivo no existe: " + nonexistentFile,
                exception.getMessage()
        );
    }

    @Test
    void validate_whenPathIsDirectory_throwsPdfAnalysisException() {
        PdfAnalysisException exception = assertThrows(
                PdfAnalysisException.class,
                () -> validator.validate(tempDir)
        );

        assertEquals(
                "La ruta no corresponde a un archivo: " + tempDir,
                exception.getMessage()
        );
    }

    @Test
    void validate_whenFileDoesNotHavePdfExtension_throwsPdfAnalysisException()
            throws IOException {

        Path textFile = Files.createFile(
                tempDir.resolve("documento.txt")
        );

        PdfAnalysisException exception = assertThrows(
                PdfAnalysisException.class,
                () -> validator.validate(textFile)
        );

        assertEquals(
                "El archivo debe tener extensión PDF: documento.txt",
                exception.getMessage()
        );
    }

    @Test
    void validate_whenPdfFileExists_doesNotThrowException()
            throws IOException {

        Path pdfFile = Files.createFile(
                tempDir.resolve("documento.pdf")
        );

        assertDoesNotThrow(
                () -> validator.validate(pdfFile)
        );
    }

    @Test
    void validate_whenPdfExtensionIsUppercase_doesNotThrowException()
            throws IOException {

        Path pdfFile = Files.createFile(
                tempDir.resolve("DOCUMENTO.PDF")
        );

        assertDoesNotThrow(
                () -> validator.validate(pdfFile)
        );
    }
}