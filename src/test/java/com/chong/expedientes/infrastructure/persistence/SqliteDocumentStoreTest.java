package com.chong.expedientes.infrastructure.persistence;

import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteDocumentStoreTest {

    @TempDir
    Path tempDir;

    private Path pdfPath;
    private Path dbPath;
    private SqliteDocumentStore store;

    @BeforeEach
    void setUp() throws Exception {
        pdfPath = tempDir.resolve("contrato.pdf");
        Files.writeString(pdfPath, "%PDF-1.4 fake");
        dbPath = tempDir.resolve("library.db");
        store = new SqliteDocumentStore(dbPath);
    }

    @AfterEach
    void tearDown() {
        if (store != null) {
            store.close();
        }
    }

    @Test
    void saveAndLoad_preservesPagesAndHash() {
        IndexedDocument document = sampleDocument(pdfPath);
        store.save(document);
        store.appendAudit("test", "saved");

        List<IndexedDocument> loaded = store.loadAll();
        assertEquals(1, loaded.size());
        assertEquals(document.sha256(), loaded.get(0).sha256());
        assertEquals(2, loaded.get(0).pages().size());
        assertEquals("página uno con folio EXP-1", loaded.get(0).pages().get(0).text());
        assertEquals(PageContent.TextSource.OCR, loaded.get(0).pages().get(1).source());
        assertTrue(store.containsSha256(document.sha256()));
    }

    @Test
    void loadAll_skipsMissingPdfFiles() throws Exception {
        store.save(sampleDocument(pdfPath));
        Files.delete(pdfPath);

        assertTrue(store.loadAll().isEmpty());
        assertFalse(store.containsSha256("hash-abc"));
    }

    @Test
    void deleteBySha256_removesDocument() {
        IndexedDocument document = sampleDocument(pdfPath);
        store.save(document);
        store.deleteBySha256(document.sha256());
        assertTrue(store.loadAll().isEmpty());
    }

    private static IndexedDocument sampleDocument(Path path) {
        return new IndexedDocument(
                "doc-1",
                path,
                path.getFileName().toString(),
                100,
                2,
                "hash-abc",
                List.of(
                        new PageContent(1, "página uno con folio EXP-1", PageContent.TextSource.EMBEDDED),
                        new PageContent(2, "página dos OCR", PageContent.TextSource.OCR)
                ),
                IndexedDocument.IndexStatus.INDEXED
        );
    }
}
