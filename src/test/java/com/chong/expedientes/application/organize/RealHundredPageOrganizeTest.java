package com.chong.expedientes.application.organize;

import com.chong.expedientes.application.detection.EntityDetector;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.PdfInfo;
import com.chong.expedientes.infrastructure.ocr.OcrEngine;
import com.chong.expedientes.infrastructure.pdf.DocumentTextService;
import com.chong.expedientes.infrastructure.pdf.PdfAnalyzerService;
import com.chong.expedientes.infrastructure.pdf.PdfAssemblyService;
import com.chong.expedientes.infrastructure.pdf.PdfFileValidator;
import com.chong.expedientes.infrastructure.pdf.PdfPageTextExtractor;
import com.chong.expedientes.infrastructure.pdf.filysystem.FileHashCalculator;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RealHundredPageOrganizeTest {

    private static final Path SAMPLE = Path.of(
            "/Users/octaviochonghernandez/Downloads/expedientes_prueba_100_paginas_desordenado.pdf"
    );

    static boolean sampleExists() {
        return Files.isRegularFile(SAMPLE);
    }

    @TempDir
    Path tempDir;

    @Test
    @EnabledIf("sampleExists")
    void sortsHundredPagesIntoOnePdfByFolio() throws Exception {
        PdfInfo info = new PdfAnalyzerService(new PdfFileValidator(), new FileHashCalculator())
                .analyze(SAMPLE);

        DocumentTextService textService = new DocumentTextService(
                new PdfPageTextExtractor(),
                new OcrEngine() {
                    @Override
                    public boolean isAvailable() {
                        return false;
                    }

                    @Override
                    public String recognize(BufferedImage image) {
                        return "";
                    }
                }
        );

        List<PageContent> pages = textService.extractPages(SAMPLE);
        IndexedDocument document = new IndexedDocument(
                "doc1",
                info.path(),
                info.fileName(),
                info.sizeBytes(),
                info.pageCount(),
                info.sha256(),
                pages,
                IndexedDocument.IndexStatus.INDEXED
        );

        var facts = new PageInventoryBuilder(new EntityDetector()).build(List.of(document));
        long withFolio = facts.stream().filter(f -> f.entities().primaryFolio().isPresent()).count();
        assertEquals(100, facts.size());
        assertEquals(100, withFolio);

        OrganizationPlan plan = new HeuristicPlanGenerator().generate(
                "un solo pdf con los folios acomodados y orden interno, llama el archivo 'expedientes acomodados v2'",
                facts
        );

        assertEquals(1, plan.operations().size());
        assertEquals(100, plan.operations().get(0).pages().size());
        assertEquals("expedientes acomodados v2.pdf", plan.operations().get(0).outputFileName());

        // Primeras 5 páginas = folio más bajo con orden interno 1..5
        for (int i = 0; i < 5; i++) {
            int sourcePage = plan.operations().get(0).pages().get(i).pageNumber();
            var fact = facts.stream().filter(f -> f.pageNumber() == sourcePage).findFirst().orElseThrow();
            assertEquals("EXP-2026-1001", fact.entities().primaryFolio().orElseThrow());
            assertEquals(i + 1, fact.entities().internalOrder().orElseThrow());
        }

        Path out = new PdfAssemblyService().createPdf(
                plan.operations().get(0),
                Map.of("doc1", document),
                tempDir
        );
        try (PDDocument result = Loader.loadPDF(out.toFile())) {
            assertEquals(100, result.getNumberOfPages());
        }
    }
}
