package com.chong.expedientes.infrastructure.filesystem;

import com.chong.expedientes.exception.PdfAnalysisException;
import com.chong.expedientes.infrastructure.pdf.filysystem.FileHashCalculator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileHashCalculatorTest {

    private final FileHashCalculator calculator = new FileHashCalculator();

    @TempDir
    Path tempDir;

    @Test
    void calculateSha256_whenCalledTwice_returnsSameHash() throws IOException {
        Path file = Files.writeString(
                tempDir.resolve("archivo.pdf"),
                "contenido de prueba"
        );

        String firstHash = calculator.calculateSha256(file);
        String secondHash = calculator.calculateSha256(file);

        assertEquals(firstHash, secondHash);
    }

    @Test
    void calculateSha256_whenTwoFilesHaveSameContent_returnsSameHash()
            throws IOException {

        Path firstFile = Files.writeString(
                tempDir.resolve("uno.pdf"),
                "mismo contenido"
        );
        Path secondFile = Files.writeString(
                tempDir.resolve("dos.pdf"),
                "mismo contenido"
        );

        String firstHash = calculator.calculateSha256(firstFile);
        String secondHash = calculator.calculateSha256(secondFile);

        assertEquals(firstHash, secondHash);
    }

    @Test
    void calculateSha256_whenContentsDiffer_returnsDifferentHashes()
            throws IOException {

        Path firstFile = Files.writeString(
                tempDir.resolve("a.pdf"),
                "contenido A"
        );
        Path secondFile = Files.writeString(
                tempDir.resolve("b.pdf"),
                "contenido B"
        );

        String firstHash = calculator.calculateSha256(firstFile);
        String secondHash = calculator.calculateSha256(secondFile);

        assertNotEquals(firstHash, secondHash);
    }

    @Test
    void calculateSha256_returnsHexStringOf64Characters() throws IOException {
        Path file = Files.writeString(
                tempDir.resolve("formato.pdf"),
                "verificar formato"
        );

        String hash = calculator.calculateSha256(file);

        assertEquals(64, hash.length());
        assertTrue(hash.matches("[0-9a-f]{64}"));
    }

    @Test
    void calculateSha256_whenFileDoesNotExist_throwsPdfAnalysisException() {
        Path missingFile = tempDir.resolve("inexistente.pdf");

        assertThrows(
                PdfAnalysisException.class,
                () -> calculator.calculateSha256(missingFile)
        );
    }
}
