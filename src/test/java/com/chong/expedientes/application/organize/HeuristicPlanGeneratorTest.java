package com.chong.expedientes.application.organize;

import com.chong.expedientes.application.detection.EntityDetector;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.PageFacts;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeuristicPlanGeneratorTest {

    private final HeuristicPlanGenerator generator = new HeuristicPlanGenerator();
    private final EntityDetector detector = new EntityDetector();

    @Test
    void generate_groupsByFolioWhenAskedToSplit() {
        List<PageFacts> pages = List.of(
                page("d1", "a.pdf", 1, "NUMERO DE FOLIO: EXP-2026-1010 Contrato"),
                page("d1", "a.pdf", 2, "NUMERO DE FOLIO: EXP-2026-1002 Anexo"),
                page("d1", "a.pdf", 3, "NUMERO DE FOLIO: EXP-2026-1002 Continuación")
        );

        OrganizationPlan plan = generator.generate(
                "Agrupa por folio y crea un PDF por folio",
                pages
        );

        assertFalse(plan.isEmpty());
        assertEquals(2, plan.operations().size());
        assertTrue(plan.operations().get(0).outputFileName().contains("1002"));
        assertEquals(2, plan.operations().get(0).pages().size());
        assertTrue(plan.operations().get(1).outputFileName().contains("1010"));
    }

    @Test
    void generate_splitsOnePdfPerFolioNamedByPerson() {
        List<PageFacts> pages = List.of(
                page("d1", "a.pdf", 1, "NUMERO DE FOLIO: EXP-2026-1010 ORDEN INTERNO: 2 de 2 Nombre: Ana Lopez"),
                page("d1", "a.pdf", 2, "NUMERO DE FOLIO: EXP-2026-1002 ORDEN INTERNO: 1 de 2 Nombre: Luis Ortega"),
                page("d1", "a.pdf", 3, "NUMERO DE FOLIO: EXP-2026-1002 ORDEN INTERNO: 2 de 2 Nombre: Luis Ortega"),
                page("d1", "a.pdf", 4, "NUMERO DE FOLIO: EXP-2026-1010 ORDEN INTERNO: 1 de 2 Nombre: Ana Lopez")
        );

        OrganizationPlan plan = generator.generate(
                "generame un pdf por cada folio y ordenalos por numero interno, "
                        + "cada pdf debe llamarse como el nombre de la persona que lleva el expediente",
                pages
        );

        assertEquals(2, plan.operations().size());
        assertTrue(plan.operations().get(0).outputFileName().toLowerCase().contains("luis"));
        assertEquals(2, plan.operations().get(0).pages().size());
        assertEquals(2, plan.operations().get(0).pages().get(0).pageNumber()); // orden 1
        assertEquals(3, plan.operations().get(0).pages().get(1).pageNumber()); // orden 2
        assertTrue(plan.operations().get(1).outputFileName().toLowerCase().contains("ana"));
    }

    @Test
    void generate_sortsAllPagesIntoOnePdfByFolioAndInternalOrderWithCustomName() {
        List<PageFacts> pages = List.of(
                page("d1", "a.pdf", 1, "NUMERO DE FOLIO: EXP-2026-1010 ORDEN INTERNO: 2 de 2"),
                page("d1", "a.pdf", 2, "NUMERO DE FOLIO: EXP-2026-1002 ORDEN INTERNO: 2 de 2"),
                page("d1", "a.pdf", 3, "NUMERO DE FOLIO: EXP-2026-1002 ORDEN INTERNO: 1 de 2"),
                page("d1", "a.pdf", 4, "NUMERO DE FOLIO: EXP-2026-1010 ORDEN INTERNO: 1 de 2")
        );

        OrganizationPlan plan = generator.generate(
                "un solo pdf con folios acomodados y llama el archivo generado 'expedientes acomodados v2'",
                pages
        );

        assertEquals(1, plan.operations().size());
        assertEquals("expedientes acomodados v2.pdf", plan.operations().get(0).outputFileName());
        assertEquals(4, plan.operations().get(0).pages().size());
        // 1002/orden1, 1002/orden2, 1010/orden1, 1010/orden2
        assertEquals(3, plan.operations().get(0).pages().get(0).pageNumber());
        assertEquals(2, plan.operations().get(0).pages().get(1).pageNumber());
        assertEquals(4, plan.operations().get(0).pages().get(2).pageNumber());
        assertEquals(1, plan.operations().get(0).pages().get(3).pageNumber());
    }

    @Test
    void generate_filtersContractTopic() {
        List<PageFacts> pages = List.of(
                page("d1", "mix.pdf", 1, "Portada general"),
                page("d1", "mix.pdf", 2, "Texto del contrato marco"),
                page("d1", "mix.pdf", 3, "Factura sin relación")
        );

        OrganizationPlan plan = generator.generate(
                "Identifica lo que corresponde al contrato y regresa un PDF",
                pages
        );

        assertEquals(1, plan.operations().size());
        assertEquals(1, plan.operations().get(0).pages().size());
        assertEquals(2, plan.operations().get(0).pages().get(0).pageNumber());
    }

    private PageFacts page(String docId, String file, int number, String text) {
        return new PageFacts(
                docId,
                file,
                Path.of(file),
                number,
                text,
                PageContent.TextSource.EMBEDDED,
                detector.detect(text)
        );
    }
}
