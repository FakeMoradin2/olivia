package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.exception.PdfAnalysisException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public class PdfFileValidator {

    public void validate(Path path) {
        if (path == null) {
            throw new PdfAnalysisException(
                    "La ruta del archivo no puede ser nula"
            );
        }

        if (!Files.exists(path)) {
            throw new PdfAnalysisException(
                    "El archivo no existe: " + path
            );
        }

        if (!Files.isRegularFile(path)) {
            throw new PdfAnalysisException(
                    "La ruta no corresponde a un archivo: " + path
            );
        }

        String fileName = path.getFileName()
                .toString()
                .toLowerCase(Locale.ROOT);

        if (!fileName.endsWith(".pdf")) {
            throw new PdfAnalysisException(
                    "El archivo debe tener extensión PDF: " + fileName
            );
        }
    }
}