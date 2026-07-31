package com.chong.expedientes.application.search;

import com.chong.expedientes.application.detection.EntityDetector;
import com.chong.expedientes.application.organize.PageInventoryBuilder;
import com.chong.expedientes.application.organize.PlanSanitizer;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.infrastructure.ai.OllamaClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContextualSearchServiceTest {

    private InMemorySearchIndex index;

    @BeforeEach
    void setUp() {
        index = new InMemorySearchIndex();
        index.index(document(
                "uuid-a",
                "contrato.pdf",
                List.of(
                        page(1, "José Pérez firma el contrato de arrendamiento del inmueble."),
                        page(2, "Cláusula de IVA retenido y pago mensual.")
                )
        ));
        index.index(document(
                "uuid-b",
                "acta.pdf",
                List.of(page(1, "Acta ordinaria sin relación con arrendamiento."))
        ));
    }

    @Test
    void search_withoutAi_usesBroadLocalSearch() {
        ContextualSearchService service = new ContextualSearchService(
                index,
                new StubOllama(false, Optional.empty()),
                new PageInventoryBuilder(new EntityDetector()),
                new PlanSanitizer()
        );

        ContextualSearchService.ContextualSearchResult result =
                service.search("recuerdo algo de arrendamiento y José");

        assertEquals("heuristic", result.engine());
        assertFalse(result.hits().isEmpty());
        assertTrue(result.hits().stream().anyMatch(hit ->
                hit.fileName().equals("contrato.pdf") && hit.pageNumber() == 1));
    }

    @Test
    void search_withAi_mergesKeywordsAndPages() {
        String json = """
                {
                  "interpretation": "Looking for José's lease agreement",
                  "keywords": ["arrendamiento", "José Pérez"],
                  "pages": [
                    {"documentId":"D0","pageNumber":1,"reason":"mentions lease"}
                  ]
                }
                """;
        ContextualSearchService service = new ContextualSearchService(
                index,
                new StubOllama(true, Optional.of(json)),
                new PageInventoryBuilder(new EntityDetector()),
                new PlanSanitizer()
        );

        ContextualSearchService.ContextualSearchResult result =
                service.search("el contrato de esa señora o señor del local");

        assertTrue(result.engine().startsWith("ollama:"));
        assertTrue(result.interpretation().toLowerCase().contains("lease"));
        assertFalse(result.hits().isEmpty());
        assertTrue(result.hits().stream().anyMatch(hit ->
                hit.fileName().equals("contrato.pdf") && hit.pageNumber() == 1));
    }

    @Test
    void searchAny_findsPagesMatchingAnyTerm() {
        List<com.chong.expedientes.domain.model.SearchHit> hits =
                index.searchAny(List.of("arrendamiento", "iva retenido"));

        assertTrue(hits.stream().anyMatch(hit ->
                hit.fileName().equals("contrato.pdf") && hit.pageNumber() == 1));
        assertTrue(hits.stream().anyMatch(hit ->
                hit.fileName().equals("contrato.pdf") && hit.pageNumber() == 2));
    }

    private static IndexedDocument document(String id, String fileName, List<PageContent> pages) {
        return new IndexedDocument(
                id,
                Path.of(fileName),
                fileName,
                1000,
                pages.size(),
                id,
                pages,
                IndexedDocument.IndexStatus.INDEXED
        );
    }

    private static PageContent page(int number, String text) {
        return new PageContent(number, text, PageContent.TextSource.EMBEDDED);
    }

    private static final class StubOllama extends OllamaClient {
        private final boolean available;
        private final Optional<String> response;

        StubOllama(boolean available, Optional<String> response) {
            super("http://127.0.0.1:9", "stub-model");
            this.available = available;
            this.response = response;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public Optional<String> chatJson(String systemPrompt, String userPrompt) {
            return response;
        }
    }
}
