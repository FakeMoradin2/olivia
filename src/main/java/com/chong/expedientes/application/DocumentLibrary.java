package com.chong.expedientes.application;

import com.chong.expedientes.application.search.InMemorySearchIndex;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.PdfInfo;
import com.chong.expedientes.domain.model.SearchHit;
import com.chong.expedientes.infrastructure.pdf.DocumentTextService;

import java.util.List;
import java.util.UUID;

/**
 * Biblioteca en memoria de documentos importados e índice de búsqueda.
 * Compartida entre las vistas de la app (singleton de sesión).
 */
public final class DocumentLibrary {

    private static final DocumentLibrary INSTANCE = new DocumentLibrary();

    private final InMemorySearchIndex searchIndex = new InMemorySearchIndex();
    private DocumentTextService textService;

    private DocumentLibrary() {
    }

    public static DocumentLibrary getInstance() {
        return INSTANCE;
    }

    public synchronized void configure(DocumentTextService textService) {
        this.textService = textService;
    }

    public synchronized IndexedDocument index(PdfInfo info) {
        if (textService == null) {
            throw new IllegalStateException("DocumentTextService no configurado");
        }

        String documentId = UUID.nameUUIDFromBytes(info.sha256().getBytes()).toString();
        List<PageContent> pages = textService.extractPages(info.path());

        IndexedDocument.IndexStatus status = resolveStatus(pages);
        IndexedDocument document = new IndexedDocument(
                documentId,
                info.path(),
                info.fileName(),
                info.sizeBytes(),
                info.pageCount(),
                info.sha256(),
                pages,
                status
        );
        searchIndex.index(document);
        return document;
    }

    public synchronized void removeBySha256(String sha256) {
        searchIndex.documents().stream()
                .filter(doc -> doc.sha256().equals(sha256))
                .map(IndexedDocument::documentId)
                .findFirst()
                .ifPresent(searchIndex::remove);
    }

    public synchronized void clear() {
        searchIndex.clear();
    }

    public List<SearchHit> search(String query) {
        return searchIndex.search(query);
    }

    public List<IndexedDocument> documents() {
        return searchIndex.documents();
    }

    public int documentCount() {
        return searchIndex.documentCount();
    }

    public boolean isOcrReady() {
        return textService != null;
    }

    private static IndexedDocument.IndexStatus resolveStatus(List<PageContent> pages) {
        if (pages.isEmpty()) {
            return IndexedDocument.IndexStatus.FAILED;
        }
        long withText = pages.stream()
                .filter(page -> page.text() != null && !page.text().isBlank())
                .count();
        if (withText == 0) {
            return IndexedDocument.IndexStatus.FAILED;
        }
        if (withText < pages.size()) {
            return IndexedDocument.IndexStatus.PARTIAL;
        }
        return IndexedDocument.IndexStatus.INDEXED;
    }
}
