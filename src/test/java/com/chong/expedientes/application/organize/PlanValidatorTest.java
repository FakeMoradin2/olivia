package com.chong.expedientes.application.organize;

import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.SourcePageRef;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlanValidatorTest {

    private final PlanValidator validator = new PlanValidator();

    @Test
    void validate_acceptsKnownPagesAndSanitizesName() {
        IndexedDocument doc = document("doc-1", 3);
        OrganizationPlan plan = new OrganizationPlan(
                "test",
                "ok",
                "heuristic",
                List.of(new CreatePdfOperation(
                        "folio 1.pdf",
                        List.of(new SourcePageRef("doc-1", 2)),
                        "motivo"
                ))
        );

        OrganizationPlan validated = validator.validate(plan, List.of(doc));
        assertEquals("folio 1.pdf", validated.operations().get(0).outputFileName());
    }

    @Test
    void validate_rejectsUnknownDocument() {
        IndexedDocument doc = document("doc-1", 2);
        OrganizationPlan plan = new OrganizationPlan(
                "test",
                "bad",
                "heuristic",
                List.of(new CreatePdfOperation(
                        "out.pdf",
                        List.of(new SourcePageRef("missing", 1)),
                        ""
                ))
        );

        assertThrows(IllegalArgumentException.class, () -> validator.validate(plan, List.of(doc)));
    }

    private IndexedDocument document(String id, int pages) {
        List<PageContent> pageContents = java.util.stream.IntStream.rangeClosed(1, pages)
                .mapToObj(i -> new PageContent(i, "texto " + i, PageContent.TextSource.EMBEDDED))
                .toList();
        return new IndexedDocument(
                id,
                Path.of(id + ".pdf"),
                id + ".pdf",
                100,
                pages,
                id,
                pageContents,
                IndexedDocument.IndexStatus.INDEXED
        );
    }
}
