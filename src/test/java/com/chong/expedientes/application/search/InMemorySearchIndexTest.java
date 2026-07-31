package com.chong.expedientes.application.search;

import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.SearchHit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemorySearchIndexTest {

    private InMemorySearchIndex index;

    @BeforeEach
    void setUp() {
        index = new InMemorySearchIndex();
        index.index(document(
                "doc-a",
                "contrato.pdf",
                List.of(
                        page(1, "El señor José Pérez firma el contrato marco."),
                        page(2, "Cláusula quinta sobre confidencialidad.")
                )
        ));
        index.index(document(
                "doc-b",
                "acta.pdf",
                List.of(
                        page(1, "Acta de la sesión ordinaria."),
                        page(3, "Se aprueba el contrato marco del proyecto.")
                )
        ));
    }

    @Test
    void search_findsWordAcrossDocumentsWithPage() {
        List<SearchHit> hits = index.search("contrato");

        assertEquals(2, hits.size());
        assertEquals("acta.pdf", hits.get(0).fileName());
        assertEquals(3, hits.get(0).pageNumber());
        assertEquals("contrato.pdf", hits.get(1).fileName());
        assertEquals(1, hits.get(1).pageNumber());
    }

    @Test
    void search_findsPhraseOnExactPage() {
        List<SearchHit> hits = index.search("contrato marco");

        assertEquals(2, hits.size());
        assertTrue(hits.stream().anyMatch(hit ->
                hit.fileName().equals("contrato.pdf") && hit.pageNumber() == 1));
        assertTrue(hits.stream().anyMatch(hit ->
                hit.fileName().equals("acta.pdf") && hit.pageNumber() == 3));
    }

    @Test
    void search_isAccentInsensitive() {
        List<SearchHit> hits = index.search("jose");

        assertEquals(1, hits.size());
        assertEquals("contrato.pdf", hits.get(0).fileName());
        assertEquals(1, hits.get(0).pageNumber());
        assertTrue(hits.get(0).snippet().contains("jose")
                || hits.get(0).snippet().contains("jose perez"));
    }

    @Test
    void search_returnsEmptyWhenNoMatch() {
        assertTrue(index.search("inexistente").isEmpty());
    }

    private static IndexedDocument document(
            String id,
            String fileName,
            List<PageContent> pages
    ) {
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
}
