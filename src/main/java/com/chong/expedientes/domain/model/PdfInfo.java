package com.chong.expedientes.domain.model;

import java.nio.file.Path;

public record PdfInfo(
        Path path,
        String fileName,
        long sizeBytes,
        int pageCount,
        String sha256
) {
}