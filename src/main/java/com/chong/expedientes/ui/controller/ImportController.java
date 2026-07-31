package com.chong.expedientes.ui.controller;

import com.chong.expedientes.application.DocumentLibrary;
import com.chong.expedientes.domain.model.IndexedDocument;
import com.chong.expedientes.domain.model.PdfInfo;
import com.chong.expedientes.exception.PdfAnalysisException;
import com.chong.expedientes.infrastructure.pdf.PdfAnalyzerService;
import com.chong.expedientes.infrastructure.pdf.PdfFileValidator;
import com.chong.expedientes.infrastructure.pdf.filysystem.FileHashCalculator;
import com.chong.expedientes.ui.Dialogs;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

public class ImportController {

    private final PdfAnalyzerService analyzerService = new PdfAnalyzerService(
            new PdfFileValidator(),
            new FileHashCalculator()
    );
    private final DocumentLibrary library = DocumentLibrary.getInstance();

    private final ObservableList<ImportedPdfRow> rows = FXCollections.observableArrayList();
    private final Set<String> loadedHashes = new HashSet<>();

    private Consumer<String> statusListener = message -> {
    };
    private Runnable onLibraryChanged = () -> {
    };

    @FXML private VBox dropZone;
    @FXML private TableView<ImportedPdfRow> pdfTable;
    @FXML private TableColumn<ImportedPdfRow, String> nameColumn;
    @FXML private TableColumn<ImportedPdfRow, String> sizeColumn;
    @FXML private TableColumn<ImportedPdfRow, String> pagesColumn;
    @FXML private TableColumn<ImportedPdfRow, String> statusColumn;
    @FXML private Label summaryLabel;
    @FXML private Label statusLabel;
    @FXML private ProgressIndicator progressIndicator;
    @FXML private Button removeButton;

    @FXML
    private void initialize() {
        nameColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().fileName()));
        sizeColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().sizeLabel()));
        pagesColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().pagesLabel()));
        statusColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().status()));

        pdfTable.setItems(rows);
        pdfTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        pdfTable.setPlaceholder(new Label("No PDFs yet. Drop files/folders or select them."));
        progressIndicator.setVisible(false);
        updateSummary();

        dropZone.setOnDragOver(this::onDragOver);
        dropZone.setOnDragDropped(this::onDragDropped);
        dropZone.setOnDragEntered(e -> dropZone.getStyleClass().add("drop-zone-active"));
        dropZone.setOnDragExited(e -> dropZone.getStyleClass().remove("drop-zone-active"));
    }

    /** Restaura en la tabla los documentos ya persistidos (sin re-OCR). */
    void restoreFromLibrary() {
        rows.clear();
        loadedHashes.clear();
        for (IndexedDocument document : library.documents()) {
            loadedHashes.add(document.sha256());
            rows.add(ImportedPdfRow.fromStored(document));
        }
        updateSummary();
        if (!rows.isEmpty()) {
            setStatus("Restored " + rows.size() + " document(s) from the previous session");
        }
    }

    void setStatusListener(Consumer<String> statusListener) {
        this.statusListener = statusListener == null ? message -> {
        } : statusListener;
    }

    void setOnLibraryChanged(Runnable onLibraryChanged) {
        this.onLibraryChanged = onLibraryChanged == null ? () -> {
        } : onLibraryChanged;
    }

    @FXML
    private void onSelectPdfs() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select PDFs");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("PDF files", "*.pdf", "*.PDF")
        );

        Window window = dropZone.getScene().getWindow();
        List<File> files = chooser.showOpenMultipleDialog(window);
        if (files == null || files.isEmpty()) {
            return;
        }

        importFiles(files.stream().map(File::toPath).toList());
    }

    @FXML
    private void onSelectFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Select folder with PDFs");

        Window window = dropZone.getScene().getWindow();
        File folder = chooser.showDialog(window);
        if (folder == null) {
            return;
        }

        importFiles(List.of(folder.toPath()));
    }

    @FXML
    private void onRemoveSelected() {
        ImportedPdfRow selected = pdfTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            setStatus("Select a file from the list to remove it.");
            return;
        }
        rows.remove(selected);
        loadedHashes.remove(selected.sha256());
        library.removeBySha256(selected.sha256());
        updateSummary();
        onLibraryChanged.run();
        setStatus("Removed: " + selected.fileName());
    }

    @FXML
    private void onClearAll() {
        rows.clear();
        loadedHashes.clear();
        library.clear();
        updateSummary();
        onLibraryChanged.run();
        setStatus("List cleared.");
    }

    private void onDragOver(DragEvent event) {
        if (event.getDragboard().hasFiles()) {
            event.acceptTransferModes(TransferMode.COPY);
        }
        event.consume();
    }

    private void onDragDropped(DragEvent event) {
        Dragboard board = event.getDragboard();
        boolean success = false;
        if (board.hasFiles()) {
            List<Path> dropped = board.getFiles().stream()
                    .map(File::toPath)
                    .toList();
            importFiles(dropped);
            success = true;
        }
        event.setDropCompleted(success);
        event.consume();
    }

    private CollectResult collectPdfPaths(List<Path> sources) {
        List<Path> pdfs = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        for (Path source : sources) {
            if (source == null) {
                continue;
            }
            if (Files.isRegularFile(source)) {
                if (isPdfFile(source)) {
                    pdfs.add(source);
                } else {
                    String name = source.getFileName() == null
                            ? String.valueOf(source)
                            : source.getFileName().toString();
                    errors.add(name + ": is not a PDF file.");
                }
                continue;
            }
            if (Files.isDirectory(source)) {
                try (Stream<Path> walk = Files.walk(source)) {
                    walk.filter(Files::isRegularFile)
                            .filter(this::isPdfFile)
                            .forEach(pdfs::add);
                } catch (IOException exception) {
                    String name = source.getFileName() == null
                            ? String.valueOf(source)
                            : source.getFileName().toString();
                    errors.add(name + ": could not read folder (" + exception.getMessage() + ").");
                }
            }
        }

        return new CollectResult(List.copyOf(pdfs), List.copyOf(errors));
    }

    private boolean isPdfFile(Path path) {
        Path fileName = path.getFileName();
        if (fileName == null) {
            return false;
        }
        return fileName.toString().toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    private void importFiles(List<Path> sources) {
        if (sources.isEmpty()) {
            return;
        }

        setBusy(true);
        setStatus("Analyzing and indexing PDFs…");

        Task<ImportBatchResult> task = new Task<>() {
            @Override
            protected ImportBatchResult call() {
                CollectResult collected = collectPdfPaths(sources);
                List<ImportedPdfRow> accepted = new ArrayList<>();
                List<String> errors = new ArrayList<>(collected.errors());
                int duplicates = 0;

                if (collected.pdfs().isEmpty() && errors.isEmpty()) {
                    errors.add("No .pdf files were found.");
                }

                for (Path path : collected.pdfs()) {
                    try {
                        PdfInfo info = analyzerService.analyze(path);
                        if (loadedHashes.contains(info.sha256())
                                || library.containsSha256(info.sha256())
                                || accepted.stream().anyMatch(r -> r.sha256().equals(info.sha256()))) {
                            duplicates++;
                            errors.add(info.fileName() + ": already in the list (duplicate).");
                            continue;
                        }

                        IndexedDocument indexed = library.index(info);
                        accepted.add(ImportedPdfRow.from(info, indexed));
                    } catch (PdfAnalysisException | IllegalStateException exception) {
                        String name = path.getFileName() == null
                                ? String.valueOf(path)
                                : path.getFileName().toString();
                        errors.add(name + ": " + exception.getMessage());
                    }
                }

                return new ImportBatchResult(accepted, errors, duplicates);
            }
        };

        task.setOnSucceeded(e -> {
            ImportBatchResult result = task.getValue();
            for (ImportedPdfRow row : result.accepted()) {
                loadedHashes.add(row.sha256());
                rows.add(row);
            }
            updateSummary();
            onLibraryChanged.run();
            setBusy(false);

            setStatus(
                    "Added: " + result.accepted().size()
                            + " · Duplicates: " + result.duplicates()
                            + " · Errors: " + result.errors().size()
            );

            if (!result.errors().isEmpty()) {
                showImportErrors(result.errors());
            }
        });

        task.setOnFailed(e -> {
            setBusy(false);
            setStatus("Import could not be completed.");
            showError("Unexpected error", String.valueOf(task.getException().getMessage()));
        });

        Thread worker = new Thread(task, "pdf-import");
        worker.setDaemon(true);
        worker.start();
    }

    private void updateSummary() {
        int totalPages = rows.stream().mapToInt(ImportedPdfRow::pageCount).sum();
        summaryLabel.setText(
                rows.size() + (rows.size() == 1 ? " file" : " files")
                        + " · " + totalPages + " pages"
        );
        removeButton.setDisable(rows.isEmpty());
    }

    private void setBusy(boolean busy) {
        progressIndicator.setVisible(busy);
        dropZone.setDisable(busy);
    }

    private void setStatus(String message) {
        statusLabel.setText(message);
        statusListener.accept(message);
    }

    private void showImportErrors(List<String> errors) {
        Dialogs.warning(dropZone, "Some files were not added", String.join("\n", errors));
    }

    private void showError(String header, String content) {
        Dialogs.error(dropZone, header, content);
    }

    public record ImportedPdfRow(
            String fileName,
            long sizeBytes,
            int pageCount,
            String sha256,
            String status
    ) {
        static ImportedPdfRow from(PdfInfo info, IndexedDocument indexed) {
            return new ImportedPdfRow(
                    info.fileName(),
                    info.sizeBytes(),
                    info.pageCount(),
                    info.sha256(),
                    statusLabel(indexed)
            );
        }

        static ImportedPdfRow fromStored(IndexedDocument indexed) {
            return new ImportedPdfRow(
                    indexed.fileName(),
                    indexed.sizeBytes(),
                    indexed.pageCount(),
                    indexed.sha256(),
                    statusLabel(indexed) + " · restored"
            );
        }

        private static String statusLabel(IndexedDocument indexed) {
            long ocrPages = indexed.pages().stream()
                    .filter(page -> page.source() == com.chong.expedientes.domain.model.PageContent.TextSource.OCR)
                    .count();
            return switch (indexed.status()) {
                case INDEXED -> ocrPages > 0 ? "Indexed (OCR)" : "Indexed";
                case PARTIAL -> "Partial";
                case FAILED -> "No text";
            };
        }

        String sizeLabel() {
            if (sizeBytes < 1024) {
                return sizeBytes + " B";
            }
            if (sizeBytes < 1024 * 1024) {
                return String.format(Locale.ROOT, "%.0f KB", sizeBytes / 1024.0);
            }
            return String.format(Locale.ROOT, "%.1f MB", sizeBytes / (1024.0 * 1024.0));
        }

        String pagesLabel() {
            return pageCount + (pageCount == 1 ? " page" : " pages");
        }
    }

    private record CollectResult(List<Path> pdfs, List<String> errors) {
    }

    private record ImportBatchResult(
            List<ImportedPdfRow> accepted,
            List<String> errors,
            int duplicates
    ) {
    }
}
