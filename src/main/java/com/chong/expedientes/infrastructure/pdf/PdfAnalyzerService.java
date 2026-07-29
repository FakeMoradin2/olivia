package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.domain.model.PdfInfo;
import com.chong.expedientes.exception.PdfAnalysisException;
import com.chong.expedientes.infrastructure.pdf.filysystem.FileHashCalculator;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class PdfAnalyzerService {

    private final PdfFileValidator validator;
    private final FileHashCalculator hashCalculator;

    public PdfAnalyzerService(
            PdfFileValidator validator,
            FileHashCalculator hashCalculator
    ) {
        this.validator = validator;
        this.hashCalculator = hashCalculator;
    }

    public PdfInfo analyze(Path path) {
        // Detiene el proceso si la ruta no es válida.
        validator.validate(path);

        try {
            // Obtiene los datos básicos del archivo.
            String fileName = path.getFileName().toString();
            long sizeBytes = Files.size(path);

            int pageCount;

            // Abre el PDF, obtiene sus páginas y lo cierra automáticamente.
            try (PDDocument document = Loader.loadPDF(path.toFile())) {
                pageCount = document.getNumberOfPages();
            }

            // Calcula el identificador único del contenido.
            String sha256 = hashCalculator.calculateSha256(path);

            // Reúne todos los datos en el record.
            return new PdfInfo(
                    path,
                    fileName,
                    sizeBytes,
                    pageCount,
                    sha256
            );

        } catch (IOException exception) {
            throw new PdfAnalysisException(
                    "No fue posible analizar el PDF: " + path,
                    exception
            );
        }
    }
}