package com.chong.expedientes.application;

import com.chong.expedientes.application.search.ContextualSearchService;
import com.chong.expedientes.application.search.InMemorySearchIndex;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;
import com.chong.expedientes.domain.model.PdfInfo;
import com.chong.expedientes.domain.model.SearchHit;
import com.chong.expedientes.infrastructure.pdf.DocumentTextService;
import com.chong.expedientes.infrastructure.persistence.DocumentStore;
import com.chong.expedientes.infrastructure.persistence.SqliteDocumentStore;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Biblioteca de documentos indexados, respaldada por SQLite local.
 * Al reabrir la app se restaura el texto ya extraído (sin rehacer OCR).
 */
public final class DocumentLibrary {

    private static final DocumentLibrary INSTANCE = new DocumentLibrary();

    private final InMemorySearchIndex searchIndex = new InMemorySearchIndex();
    private final ContextualSearchService contextualSearch = new ContextualSearchService(searchIndex);
    private DocumentTextService textService;
    private DocumentStore store;

    private DocumentLibrary() {
    }

    public static DocumentLibrary getInstance() {
        return INSTANCE;
    }

    public synchronized void configure(DocumentTextService textService) {
        this.textService = textService;
    }

    /**
     * Abre (o crea) la base local y restaura documentos cuyo PDF sigue en disco.
     *
     * @return cantidad de documentos restaurados
     */
    public synchronized int openPersistence(Path databaseFile) {
        closePersistence();
        this.store = new SqliteDocumentStore(databaseFile);
        searchIndex.clear();
        List<IndexedDocument> restored = store.loadAll();
        for (IndexedDocument document : restored) {
            searchIndex.index(document);
        }
        store.appendAudit("library_opened", restored.size() + " document(s) restored");
        return restored.size();
    }

    /** Para pruebas: inyecta un almacén ya abierto. */
    synchronized void openPersistence(DocumentStore store) {
        closePersistence();
        this.store = store;
        searchIndex.clear();
        for (IndexedDocument document : store.loadAll()) {
            searchIndex.index(document);
        }
    }

    public synchronized void closePersistence() {
        if (store != null) {
            try {
                store.close();
            } finally {
                store = null;
            }
        }
    }

    public synchronized IndexedDocument index(PdfInfo info) {
        if (textService == null) {
            throw new IllegalStateException("DocumentTextService not configured");
        }

        // Reutilizar texto/OCR ya persistido para el mismo hash.
        if (store != null) {
            Optional<IndexedDocument> cached = store.findBySha256(info.sha256());
            if (cached.isPresent()) {
                IndexedDocument existing = cached.get();
                IndexedDocument refreshed = new IndexedDocument(
                        existing.documentId(),
                        info.path(),
                        info.fileName(),
                        info.sizeBytes(),
                        info.pageCount(),
                        info.sha256(),
                        existing.pages(),
                        existing.status()
                );
                if (!existing.path().toAbsolutePath().equals(info.path().toAbsolutePath())) {
                    store.save(refreshed);
                    store.appendAudit("document_path_updated", info.fileName() + " · " + info.sha256());
                }
                searchIndex.index(refreshed);
                return refreshed;
            }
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
        if (store != null) {
            store.save(document);
            store.appendAudit("document_indexed", document.fileName() + " · pages=" + document.pageCount());
        }
        return document;
    }

    public synchronized void removeBySha256(String sha256) {
        searchIndex.documents().stream()
                .filter(doc -> doc.sha256().equals(sha256))
                .map(IndexedDocument::documentId)
                .findFirst()
                .ifPresent(id -> {
                    searchIndex.remove(id);
                    if (store != null) {
                        store.deleteByDocumentId(id);
                        store.appendAudit("document_removed", sha256);
                    }
                });
    }

    public synchronized void clear() {
        searchIndex.clear();
        if (store != null) {
            store.clear();
            store.appendAudit("library_cleared", "Library cleared by user");
        }
    }

    public synchronized boolean containsSha256(String sha256) {
        if (searchIndex.documents().stream().anyMatch(doc -> doc.sha256().equals(sha256))) {
            return true;
        }
        return store != null && store.containsSha256(sha256);
    }

    public List<SearchHit> search(String query) {
        return searchIndex.search(query);
    }

    public ContextualSearchService.ContextualSearchResult searchWithContext(String context) {
        return contextualSearch.search(context);
    }

    public boolean isAiSearchAvailable() {
        return contextualSearch.isAiAvailable();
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

    public boolean isPersistenceOpen() {
        return store != null;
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
