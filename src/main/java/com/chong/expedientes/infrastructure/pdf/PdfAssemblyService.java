package com.chong.expedientes.infrastructure.pdf;

import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.SourcePageRef;
import com.chong.expedientes.exception.PdfAnalysisException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Ensambla PDFs nuevos a partir de páginas de originales. No modifica originales.
 */
public class PdfAssemblyService {

    public Path createPdf(
            CreatePdfOperation operation,
            Map<String, IndexedDocument> documentsById,
            Path outputDirectory
    ) {
        try {
            Files.createDirectories(outputDirectory);
            Path output = uniquePath(outputDirectory.resolve(operation.outputFileName()));

            // Cache de documentos abiertos para no releer el mismo PDF mil veces.
            Map<String, PDDocument> openDocs = new HashMap<>();
            try (PDDocument target = new PDDocument()) {
                for (SourcePageRef ref : operation.pages()) {
                    IndexedDocument sourceMeta = documentsById.get(ref.documentId());
                    if (sourceMeta == null) {
                        throw new PdfAnalysisException("Documento no encontrado: " + ref.documentId());
                    }

                    PDDocument source = openDocs.computeIfAbsent(ref.documentId(), id -> {
                        try {
                            return Loader.loadPDF(sourceMeta.path().toFile());
                        } catch (IOException e) {
                            throw new PdfAnalysisException(
                                    "No se pudo abrir original: " + sourceMeta.fileName(), e
                            );
                        }
                    });

                    if (ref.pageNumber() > source.getNumberOfPages()) {
                        throw new PdfAnalysisException(
                                "Página inválida " + ref.pageNumber() + " en " + sourceMeta.fileName()
                        );
                    }

                    PDPage page = source.getPage(ref.pageNumber() - 1);
                    target.importPage(page);
                }
                target.save(output.toFile());
            } finally {
                for (PDDocument doc : openDocs.values()) {
                    try {
                        doc.close();
                    } catch (IOException ignored) {
                        // best effort
                    }
                }
            }

            return output;
        } catch (IOException exception) {
            throw new PdfAnalysisException(
                    "No se pudo generar PDF: " + operation.outputFileName(),
                    exception
            );
        }
    }

    private Path uniquePath(Path desired) {
        if (!Files.exists(desired)) {
            return desired;
        }
        String fileName = desired.getFileName().toString();
        String base = fileName.endsWith(".pdf")
                ? fileName.substring(0, fileName.length() - 4)
                : fileName;
        Path parent = desired.getParent();
        int i = 2;
        while (true) {
            Path candidate = parent.resolve(base + "_" + i + ".pdf");
            if (!Files.exists(candidate)) {
                return candidate;
            }
            i++;
        }
    }
}
