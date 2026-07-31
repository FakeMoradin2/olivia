package com.chong.expedientes.application;

import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.PdfInfo;
import com.chong.expedientes.infrastructure.pdf.DocumentTextService;
import com.chong.expedientes.infrastructure.persistence.SqliteDocumentStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentLibraryPersistenceTest {

    @TempDir
    Path tempDir;

    private DocumentLibrary library;
    private Path pdfPath;
    private AtomicInteger extractCalls;

    @BeforeEach
    void setUp() throws Exception {
        pdfPath = tempDir.resolve("doc.pdf");
        Files.writeString(pdfPath, "%PDF-1.4");
        extractCalls = new AtomicInteger();

        library = DocumentLibrary.getInstance();
        library.closePersistence();
        // clear in-memory state from other tests
        library.clear();

        DocumentTextService textService = new DocumentTextService(null, null) {
            @Override
            public List<PageContent> extractPages(Path path) {
                extractCalls.incrementAndGet();
                return List.of(new PageContent(1, "texto indexado", PageContent.TextSource.OCR));
            }
        };
        library.configure(textService);
        library.openPersistence(new SqliteDocumentStore(tempDir.resolve("lib.db")));
    }

    @AfterEach
    void tearDown() {
        library.clear();
        library.closePersistence();
    }

    @Test
    void index_persistsAndSkipsReExtractionOnSameHash() {
        PdfInfo info = new PdfInfo(pdfPath, "doc.pdf", 10, 1, "sha-1");

        IndexedDocument first = library.index(info);
        assertEquals(1, extractCalls.get());
        assertEquals(1, library.documentCount());

        library.closePersistence();
        library.openPersistence(new SqliteDocumentStore(tempDir.resolve("lib.db")));

        assertEquals(1, library.documentCount());
        IndexedDocument second = library.index(info);
        assertEquals(1, extractCalls.get(), "No debe rehacer OCR si el hash ya está guardado");
        assertEquals(first.pages().get(0).text(), second.pages().get(0).text());
        assertTrue(library.containsSha256("sha-1"));
    }
}
