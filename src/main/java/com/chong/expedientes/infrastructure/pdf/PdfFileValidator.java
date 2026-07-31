package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.exception.PdfAnalysisException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

public class PdfFileValidator {

    public void validate(Path path) {
        if (path == null) {
            throw new PdfAnalysisException(
                    "File path cannot be null"
            );
        }

        if (!Files.exists(path)) {
            throw new PdfAnalysisException(
                    "File does not exist: " + path
            );
        }

        if (!Files.isRegularFile(path)) {
            throw new PdfAnalysisException(
                    "Path is not a file: " + path
            );
        }

        String fileName = path.getFileName()
                .toString()
                .toLowerCase(Locale.ROOT);

        if (!fileName.endsWith(".pdf")) {
            throw new PdfAnalysisException(
                    "File must have a PDF extension: " + fileName
            );
        }
    }
}