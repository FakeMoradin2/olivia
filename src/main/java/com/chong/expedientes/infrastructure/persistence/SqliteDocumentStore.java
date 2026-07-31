package com.chong.expedientes.infrastructure.persistence;

import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PageContent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Almacén SQLite local: documentos importados, texto por página y auditoría básica.
 */
public final class SqliteDocumentStore implements DocumentStore {

    private final Connection connection;

    public SqliteDocumentStore(Path databaseFile) {
        try {
            Path parent = databaseFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Class.forName("org.sqlite.JDBC");
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile.toAbsolutePath());
            try (Statement pragma = connection.createStatement()) {
                pragma.execute("PRAGMA foreign_keys = ON");
                pragma.execute("PRAGMA journal_mode = WAL");
            }
            migrate();
        } catch (ClassNotFoundException | IOException | SQLException exception) {
            throw new PersistenceException("Could not open local database: " + exception.getMessage(), exception);
        }
    }

    private void migrate() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS documents (
                      document_id TEXT PRIMARY KEY,
                      path TEXT NOT NULL,
                      file_name TEXT NOT NULL,
                      size_bytes INTEGER NOT NULL,
                      page_count INTEGER NOT NULL,
                      sha256 TEXT NOT NULL UNIQUE,
                      status TEXT NOT NULL,
                      indexed_at TEXT NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS pages (
                      document_id TEXT NOT NULL,
                      page_number INTEGER NOT NULL,
                      text TEXT NOT NULL,
                      source TEXT NOT NULL,
                      PRIMARY KEY (document_id, page_number),
                      FOREIGN KEY (document_id) REFERENCES documents(document_id) ON DELETE CASCADE
                    )
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS audit_events (
                      id INTEGER PRIMARY KEY AUTOINCREMENT,
                      created_at TEXT NOT NULL,
                      event_type TEXT NOT NULL,
                      detail TEXT
                    )
                    """);
            statement.execute("CREATE INDEX IF NOT EXISTS idx_documents_sha256 ON documents(sha256)");
        }
    }

    @Override
    public synchronized void save(IndexedDocument document) {
        try {
            connection.setAutoCommit(false);
            try (PreparedStatement deletePages = connection.prepareStatement(
                    "DELETE FROM pages WHERE document_id = ?");
                 PreparedStatement upsertDoc = connection.prepareStatement("""
                         INSERT INTO documents(document_id, path, file_name, size_bytes, page_count, sha256, status, indexed_at)
                         VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                         ON CONFLICT(document_id) DO UPDATE SET
                           path = excluded.path,
                           file_name = excluded.file_name,
                           size_bytes = excluded.size_bytes,
                           page_count = excluded.page_count,
                           sha256 = excluded.sha256,
                           status = excluded.status,
                           indexed_at = excluded.indexed_at
                         """);
                 PreparedStatement insertPage = connection.prepareStatement("""
                         INSERT INTO pages(document_id, page_number, text, source)
                         VALUES (?, ?, ?, ?)
                         """)) {

                deletePages.setString(1, document.documentId());
                deletePages.executeUpdate();

                upsertDoc.setString(1, document.documentId());
                upsertDoc.setString(2, document.path().toAbsolutePath().toString());
                upsertDoc.setString(3, document.fileName());
                upsertDoc.setLong(4, document.sizeBytes());
                upsertDoc.setInt(5, document.pageCount());
                upsertDoc.setString(6, document.sha256());
                upsertDoc.setString(7, document.status().name());
                upsertDoc.setString(8, Instant.now().toString());
                upsertDoc.executeUpdate();

                for (PageContent page : document.pages()) {
                    insertPage.setString(1, document.documentId());
                    insertPage.setInt(2, page.pageNumber());
                    insertPage.setString(3, page.text() == null ? "" : page.text());
                    insertPage.setString(4, page.source().name());
                    insertPage.addBatch();
                }
                insertPage.executeBatch();
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Could not save document", exception);
        }
    }

    @Override
    public synchronized void deleteByDocumentId(String documentId) {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM documents WHERE document_id = ?")) {
            statement.setString(1, documentId);
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new PersistenceException("Could not delete document", exception);
        }
    }

    @Override
    public synchronized void deleteBySha256(String sha256) {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM documents WHERE sha256 = ?")) {
            statement.setString(1, sha256);
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new PersistenceException("Could not delete by hash", exception);
        }
    }

    @Override
    public synchronized void clear() {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM pages");
            statement.executeUpdate("DELETE FROM documents");
        } catch (SQLException exception) {
            throw new PersistenceException("Could not clear library", exception);
        }
    }

    @Override
    public synchronized List<IndexedDocument> loadAll() {
        List<IndexedDocument> documents = new ArrayList<>();
        List<String> staleIds = new ArrayList<>();

        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT document_id, path, file_name, size_bytes, page_count, sha256, status FROM documents ORDER BY indexed_at");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                String documentId = rs.getString("document_id");
                Path path = Path.of(rs.getString("path"));
                if (!Files.isRegularFile(path)) {
                    staleIds.add(documentId);
                    continue;
                }
                List<PageContent> pages = loadPages(documentId);
                documents.add(new IndexedDocument(
                        documentId,
                        path,
                        rs.getString("file_name"),
                        rs.getLong("size_bytes"),
                        rs.getInt("page_count"),
                        rs.getString("sha256"),
                        pages,
                        IndexedDocument.IndexStatus.valueOf(rs.getString("status"))
                ));
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Could not load library", exception);
        }

        for (String staleId : staleIds) {
            deleteByDocumentId(staleId);
            appendAudit("document_missing", "Removed from database: file not found · " + staleId);
        }
        return List.copyOf(documents);
    }

    @Override
    public synchronized Optional<IndexedDocument> findBySha256(String sha256) {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT document_id, path, file_name, size_bytes, page_count, sha256, status FROM documents WHERE sha256 = ?")) {
            statement.setString(1, sha256);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                String documentId = rs.getString("document_id");
                Path path = Path.of(rs.getString("path"));
                if (!Files.isRegularFile(path)) {
                    deleteByDocumentId(documentId);
                    return Optional.empty();
                }
                return Optional.of(new IndexedDocument(
                        documentId,
                        path,
                        rs.getString("file_name"),
                        rs.getLong("size_bytes"),
                        rs.getInt("page_count"),
                        rs.getString("sha256"),
                        loadPages(documentId),
                        IndexedDocument.IndexStatus.valueOf(rs.getString("status"))
                ));
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Could not look up by hash", exception);
        }
    }

    @Override
    public synchronized boolean containsSha256(String sha256) {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM documents WHERE sha256 = ? LIMIT 1")) {
            statement.setString(1, sha256);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Could not query hash", exception);
        }
    }

    @Override
    public synchronized void appendAudit(String eventType, String detail) {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO audit_events(created_at, event_type, detail) VALUES (?, ?, ?)")) {
            statement.setString(1, Instant.now().toString());
            statement.setString(2, eventType == null ? "" : eventType);
            statement.setString(3, detail);
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new PersistenceException("Could not write audit event", exception);
        }
    }

    private List<PageContent> loadPages(String documentId) throws SQLException {
        List<PageContent> pages = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT page_number, text, source FROM pages WHERE document_id = ? ORDER BY page_number")) {
            statement.setString(1, documentId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    pages.add(new PageContent(
                            rs.getInt("page_number"),
                            rs.getString("text"),
                            PageContent.TextSource.valueOf(rs.getString("source"))
                    ));
                }
            }
        }
        return List.copyOf(pages);
    }

    @Override
    public synchronized void close() {
        try {
            if (!connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException exception) {
            throw new PersistenceException("Could not close local database", exception);
        }
    }
}
