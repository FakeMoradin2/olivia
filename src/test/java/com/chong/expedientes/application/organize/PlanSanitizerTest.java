package com.chong.expedientes.application.organize;

import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.SourcePageRef;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanSanitizerTest {

    private final PlanSanitizer sanitizer = new PlanSanitizer();

    @Test
    void sanitize_mapsHallucinatedUuidToSingleSelectedDocument() {
        IndexedDocument doc = document("real-id", "contrato.pdf", 5);
        OrganizationPlan dirty = new OrganizationPlan(
                "agrupa",
                "mal",
                "ollama",
                List.of(new CreatePdfOperation(
                        "salida.pdf",
                        List.of(
                                new SourcePageRef("123e4567-e89b-12d3-a456-426614174000", 1),
                                new SourcePageRef("123e4567-e89b-12d3-a456-426614174000", 2)
                        ),
                        "test"
                ))
        );

        Optional<OrganizationPlan> clean = sanitizer.sanitize(dirty, List.of(doc));

        assertTrue(clean.isPresent());
        assertEquals("real-id", clean.get().operations().get(0).pages().get(0).documentId());
        assertEquals(2, clean.get().operations().get(0).pages().size());
    }

    @Test
    void sanitize_mapsShortAlias() {
        IndexedDocument doc = document("real-id", "a.pdf", 3);
        OrganizationPlan dirty = new OrganizationPlan(
                "x",
                "y",
                "ollama",
                List.of(new CreatePdfOperation(
                        "out.pdf",
                        List.of(new SourcePageRef("D0", 1)),
                        ""
                ))
        );

        Optional<OrganizationPlan> clean = sanitizer.sanitize(dirty, List.of(doc));
        assertTrue(clean.isPresent());
        assertEquals("real-id", clean.get().operations().get(0).pages().get(0).documentId());
    }

    private IndexedDocument document(String id, String name, int pages) {
        List<PageContent> pageContents = java.util.stream.IntStream.rangeClosed(1, pages)
                .mapToObj(i -> new PageContent(i, "t" + i, PageContent.TextSource.EMBEDDED))
                .toList();
        return new IndexedDocument(
                id,
                Path.of(name),
                name,
                10,
                pages,
                id,
                pageContents,
                IndexedDocument.IndexStatus.INDEXED
        );
    }
}
