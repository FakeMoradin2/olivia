package com.chong.expedientes.infrastructure.persistence;

import com.chong.expedientes.domain.model.IndexedDocument;

import java.util.List;
import java.util.Optional;

/**
 * Persistencia local del índice documental (texto OCR, hashes, rutas).
 */
public interface DocumentStore extends AutoCloseable {

    void save(IndexedDocument document);

    void deleteByDocumentId(String documentId);

    void deleteBySha256(String sha256);

    void clear();

    List<IndexedDocument> loadAll();

    Optional<IndexedDocument> findBySha256(String sha256);

    boolean containsSha256(String sha256);

    void appendAudit(String eventType, String detail);

    @Override
    void close();
}
